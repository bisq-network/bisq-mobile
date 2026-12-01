# Trade detail: common layer proposal (1.1.0 base)

Starting point: the MVIP sweep (groups 1–3) is done. All trade-detail presenters expose `uiState` + `onAction`. Verified on the combined tree: presentation 1865 / Connect 1701 / node 316 tests green; iOS (presentation + Connect) compiles; ktlint clean.

## What is duplicated today

| # | Duplication | Where | Size |
|---|---|---|---|
| 1 | **Trade binding.** Each presenter reads `selectedTrade` its own way: live collect, captured at attach, `require`/`requireNotNull`, or an `attachedTrade` snapshot. MainChain3b alone reads it three ways. The "trade selected when attached" reasoning comment is copy-pasted. | 15 of 20 presenters | ~10–20 lines each |
| 2 | **Trade action + failure handling.** It is the same shape everywhere: guard flow, capture `tradeId`, call the facade, handle the failure. Failure handling is inconsistent: `handleError` (header, 2a), snackbar (interrupted), log only (3a, whose TODO says the user gets no error), nothing (2b, both Lightning 3b, MainChain 3b, State4 partly). Two places map `TradeNotFoundException` to the not-found text by hand. | 12 actions in 10 presenters | ~8–15 lines each |
| 3 | **Trade-state sets.** The "aborted" set (rejected / cancelled / failed) and the related `when` mappings are defined in three places. | OpenTrade, header, InterruptedTrade | 3 copies |
| 4 | **Mediation request.** The request, the `MediatorNotAvailableException` mapping, and the confirm → error dialogs exist twice in presenters and three times in UI (header dialogs in `OpenTradeScreen`, `InterruptedTradePane`, the out-of-sync pane callback). | header, InterruptedTrade, OpenTradeScreen, TradeOutOfSyncPane | ~60 lines + 3 dialog sets |
| 5 | **Waiting-step panes.** `BuyerState2b`, `BuyerState3a` and `SellerState2a` have identical presenters (only names differ) and near-identical composables: an image, a headline and an info text. | 3 presenters + 3 composables | ~170 lines → ~60 |
| 6 | **State4 role subclasses.** `BuyerState4Presenter` and `SellerState4Presenter` are identical except for their names. | 2 presenters + 2 composables | small |
| 7 | **MainChain 3b composables.** Buyer and seller differ in 52 of 192 lines: the tx-id field, `isError`/`bottomMessage`, keyboard options, and the explorer-error handling, which is inconsistent between them. | 2 composables | ~190 lines → ~110 |
| 8 | **Out-of-sync / mediation banner state.** It is spread across `OpenTradeUiState` plus a header action through a cross-presenter callback. | OpenTradeScreen, TradeOutOfSyncPane | wiring |

## Proposed common layer

1. **`TradeStepPresenter`** is an abstract base for every presenter that acts on one trade: the step panes, the header, InterruptedTrade and TradeFlow.
   - It owns `trade: StateFlow<TradeItemPresentationModel?>` and `tradeId`, under one binding rule: **one trade per screen, bound once**. That rule is safe because `OpenTradeScreen` is keyed on `tradeId`.
   - In this PR its source stays `selectedTrade`. In B2 it becomes the route handle, a change to **one class** instead of 15.
   - It removes (1) and the MainChain triple read.
2. **`runTradeAction(guard, name) { tradeId -> facadeCall(tradeId) }`** lives on that base.
   - It captures the id at tap, runs the guard, and maps every failure the same way: `TradeNotFoundException` gets the shared not-found message (the #2005 leftover), anything else goes to `handleError`.
   - It removes (2).
   - **Behaviour change:** failures that are silent today (3a, 2b, Lightning 3b, MainChain completion) become visible to the user.
3. **Trade-state classification** becomes one extension set on `BisqEasyTradeStateEnum` in `shared/domain`: `isAborted`, `isRejected`, `isCancelled`, `isFailed`, `isCompleted`. It removes (3) and is unit-testable in isolation.
4. **`TradeMediationController`** is a small helper used by the header and InterruptedTrade. It provides request mediation, the error mapping, and the dialog state, with one shared `MediationDialogs` composable. It removes (4) and the out-of-sync callback (8).
5. **`TradeWaitingStepPresenter` + `TradeWaitingStep(image, headline, info)`** replace 2b (buyer), 3a (buyer) and 2a (seller). Each step keeps a thin composable that only supplies its texts. This removes (5).
6. **One `State4Presenter`** replaces the role subclasses; the role comes from the trade. This removes (6).
7. **`MainChain3bContent`** is one composable with the role differences as parameters (the tx-id field slot and the error options). The explorer-error handling is made consistent, which is a small, deliberate behaviour fix. This removes (7).

## Test plan (test-first per item)

- Base: binding, the tradeId captured at tap, and the failure mapping (not-found, generic, success).
- Classification: an exhaustive table test over `BisqEasyTradeStateEnum`.
- Mediation controller: request success, mediator unavailable, generic failure, dialog transitions.
- Waiting step and MainChain3b content: UI tests per role.
- Pane tests shrink to what is specific to each pane. Existing behaviour tests stay unless they move to the base.
- Full verification as now, plus an emulator smoke test of one buyer trade and one seller trade, Lightning and main chain.

## Decisions needed

1. **Uniform failure handling (item 2):** silent failures become user-visible errors. Recommended: yes.
2. **Collapse the waiting steps and the State4 role subclasses (items 5–6):** recommended yes. `TradeStatesProvider` shrinks with them.
3. **Lazy step-presenter creation:** today `TradeStatesProvider` builds all 14 step presenters for every trade screen. Recommended: defer to B2, where presenters get per-screen scoping through `parametersOf` anyway.
4. **Out of scope:** `MainPresenter` duplicates `OpenTradePresenter`'s unread-count logic. It sits outside trade-detail; that should be a separate issue.

## Commit plan for this PR

1. MVIP: light panes + TradeFlow (group 1)
2. MVIP: SellerState1, SellerState3a, MainChain3b (group 2)
3. MVIP: OpenTrade + header (group 3)
4. Trade-state classification (domain)
5. `TradeStepPresenter` + `runTradeAction`, migrating presenters onto it
6. Mediation controller + shared dialogs
7. Waiting step + State4 collapse
8. MainChain3b shared content
