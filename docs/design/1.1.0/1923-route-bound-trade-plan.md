# #1923 — Make the route the only source of a screen's trade (plan)

## Where we are

- **#2005 (merged):** every action in `TradesServiceFacade` takes an explicit `tradeId`. Client and node resolve the trade by that id, and a trade that is not open fails with `TradeNotFoundException`.
- **#2076 (merged, closed #2075):** `openDeepLink` replaces the top entry when the same destination is opened with different args. `OpenTradeScreen` is wrapped in `key(tradeId)`. The header, interrupted pane, 1a, 3a and State4 bind to the trade they attached with. `OpenTradeScreenTradeSwitchUiTest` guards against regressions.

The wrong-trade-action bug found in the field is fixed. What #1923 still owns is the **implicit contract** that makes it safe today:

1. Each trade screen must call `selectOpenTradeWhenSynced(routeId)` on entry, before its children compose.
2. Child presenters read the shared `tradesServiceFacade.selectedTrade` at attach time and assume it equals the route.
3. The trade chat facades (client and node) send, react and un-react to whichever channel `selectedTrade` points at. The chat screen's route is not consulted.

If any one of these breaks (a new screen, an animation overlap, a reorder in `initialize`), we have a wrong-trade bug again. The chat case would be the worst one: a message sent to the wrong peer is a privacy leak, not only a correctness bug.

## Repro results (PR A)

- **Trade chat send and reactions, confirmed on Connect and Easy.** `ClientTradeChatTradeSwitchTest` and `NodeTradeChatTradeSwitchTest` run the real `TradeChatPresenter` on the real chat facade. The chat is opened on trade A, then `selectOpenTrade(C)` is called, as `TakeOfferCoordinator` does when a take-offer completes. The send, the added reaction and the removed reaction all reached trade C's channel. All 6 tests were red before the fix.
- **How it is reached in the app:** take an offer and, while the take-offer is in progress, tap a trade chat notification for trade A. `TakeOfferReviewScreen` uses `RememberPresenterLifecycle`, so its `presenterScope` lives until the review leaves composition, and that is after the chat's enter transition. If the take-offer completes inside that window, `TradeChat(A)` has already selected A, and the new trade C now overwrites the selection. Every message after that goes to C's peer. This path is inferred from the lifecycle code; it has not been reproduced on a device. The window is short, roughly a transition.
- **Push another trade's screen, then go back: does not reproduce.** `TradeChatScreen` gets its presenter through `koinInject`, so re-entering the screen builds a new presenter, and that presenter re-selected its trade.
- **Two screens overlapping during a transition:** not tested separately. After PR A the chat no longer reads the selection, so the overlap no longer matters for the chat. The trade detail screen is PR B's.

## Inventory (origin/main, 56b759095)

- `selectedTrade` appears in about 37 non-test files and 28 test files.
- **Domain/facades:** `TradesServiceFacade` (+ `selectOpenTrade`, `selectOpenTradeWhenSynced`), `BaseTradesServiceFacade`, the client and node `TradesServiceFacade`s, and the client and node `TradeChatMessagesServiceFacade`s. In those chat facades, `sendChatMessage`, the two reaction calls and the client's `selectedTrade.collect { updateChatMessages }` all depend on the selection.
- **Presentation:** `OpenTradePresenter` already keeps its own `_selectedTrade` resolved from the route, so it is close to the target shape. `TradeFlowPresenter` reads `require(selectedTrade.value != null)` at attach. About 12 state presenters and their panes read `selectedTrade`. `TradeChatPresenter` resolves from the route but sends through the facade's selection.
- **Not in scope:** `ClosedTradeListUiState.selectedTradeForDetails` is local UI state that only shares the name.
- **Callers of the global select:** `TakeOfferCoordinator` (after take-offer), `OpenTradePresenter.initialize`, `TradeChatPresenter.initialize`.

## Proposed approach

### Step 0: reproduce before fixing (test-first)

Add UI and presenter tests in the style of `OpenTradeScreenTradeSwitchUiTest` for the cases that are still hypotheses:

- **Chat:** with `TradeChat(A)` on screen, the selection moves to B (notification push, take-offer completion, or another screen's `initialize`), then the user sends → the message must go to A's channel. On re-entry the chat presenter re-selects A, which probably masks the navigation path. The direct "selection changes while chat is attached" case should reproduce.
- **Navigation transition overlap:** while the exiting screen of trade A and the entering screen of trade B are both composed, does any presenter of A act on B?

If the chat case reproduces, it is a candidate to ship ahead of the rest as a small, separate PR (steps 1–2 only).

### Step 1: domain — look up by id, stop selecting

- Add `TradesServiceFacade.observeOpenTrade(tradeId): Flow<TradeItemPresentationModel?>`, derived from `openTradeItems`.
- Add `awaitOpenTrade(tradeId)`. It keeps the cold-start "empty list means not yet synced" wait from `selectOpenTradeWhenSynced`, minus the select.
- Both are extension or default functions on the interface, so the client and node facades and the fakes only change if they need to.

### Step 2: chat facades take the trade explicitly

- `sendChatMessage`, `addReaction` and `removeReaction` take `tradeId` (or `channelId`) on both client and node. Missing trade → `Result.failure(TradeNotFoundException)`, the same contract as #2005.
- Client: drop the `selectedTrade.collect { updateChatMessages(it.tradeId) }` trigger. The `openTradeItems.collect` loop already covers every trade. If a priority refresh is still wanted, `TradeChatPresenter` calls it explicitly with its route id.
- No wire or API change: Connect already sends the `channelId` over REST. Older nodes are not affected.

### Step 3: presentation — one trade handle per screen, passed down

- `OpenTradePresenter` resolves the trade with `awaitOpenTrade(routeId)` and no longer selects.
- Introduce a small per-screen handle, `OpenTradeHandle(tradeId, trade: StateFlow<TradeItemPresentationModel?>)`, created in `OpenTradeContent` inside the existing `key(tradeId)`. It is passed with `koinInject { parametersOf(handle) }`, the same precedent as `PublicChatThread`.
- `TradeFlowPresenter`, `TradeDetailsHeaderPresenter`, `InterruptedTradePresenter`, `TradeStatesProvider` and every state presenter take the handle instead of reading `tradesServiceFacade.selectedTrade`. This removes the "attach-time capture" workaround added in #2076, because the trade is fixed by construction.
- `TradeChatPresenter` uses the same handle shape (or just `tradeId`) and passes it into the step 2 facade calls.
- `TakeOfferCoordinator` stops selecting and only navigates with the new `tradeId`.

### Step 4: delete the global selection

- Remove `selectedTrade`, `selectOpenTrade` and `selectOpenTradeWhenSynced` from `TradesServiceFacade`, `BaseTradesServiceFacade`, the client and node facades, the fakes and the catalog entries.
- Update the 28 test files. Most are mechanical: they build presenters with a handle instead of seeding the fake's selection.
- Keep `OpenTradeScreenTradeSwitchUiTest` and the #2005 "switch the selection before acting" tests. Rewrite the latter as "two screens or handles, act on one", because there is no shared selection left to switch.

### Step 5: #2005 leftovers

- A shared "trade not found" message and mapping for `TradeNotFoundException`. Today each presenter phrases it differently.
- Unify the guard pattern, including the `reEnableGuardOnComplete = false` cases. With per-trade presenters from `key(tradeId)` and the handle, these may no longer need special handling.

## Decisions needed

1. **Per-trade nested nav graph (OpenTrade + TradeChat).** This was part of the original 1.1.0 idea. Once both screens take the trade from their route (steps 2–3), the graph adds nothing for correctness; it would only help with sharing presenter state between detail and chat, and we do not need that today. **Recommendation:** drop it from #1923 and revisit only if a shared-state need appears.
2. **MVIP migration of the touched presenters.** The standing rule is to migrate when touched, first, as its own step. Already MVIP or partly: header, interrupted, 1a, 2a, State4, seller 3a QR. Still old style: `OpenTradePresenter`, `TradeFlowPresenter`, `TradeChatPresenter`, and about 9 trivial state panes. **Recommendation:** do it as a preceding PR, *MVIP trade-detail sweep*, with the 9 trivial panes as one commit and OpenTrade, TradeFlow and TradeChat each as their own commit. Then #1923 lands on clean presenters and its diff stays about the trade source only. The alternative is to exempt this work from the rule and migrate later. That keeps #1923 smaller, but the same files get touched twice.
3. **PR split.**
   - PR A: steps 0–2, domain + chat facades. Small, and can ship early if the chat repro hits.
   - PR B: step 3, presentation handle.
   - PR C: steps 4–5, delete and cleanup.

   B and C can merge into one PR if B ends up mechanical.

## Risks / checks

- Cold start through a deep link: `awaitOpenTrade` must keep the current "wait for first sync" behaviour. Covered by the existing #1821 deep-link tests plus one new test.
- Node and client parity: every facade change gets tests on both (`:apps:clientApp:testGoogleDebugUnitTest`, nodeApp unit tests).
- iOS: `parametersOf` with a non-primitive handle is fine in K/N, since `PublicChatThread` already does it. Still, compile the iOS target.
- Smoke test on Connect and Easy: a trade through 1a → 2a → 3b → close; chat send/react while a notification for another trade arrives; take-offer → lands on the new trade.
