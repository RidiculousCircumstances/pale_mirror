# Pending trade policy transfer

Independent current-source review:16methods,13DELETE/3MERGE. Not implemented. Public market is active: FrontierV3OwnedTrade307 → TradeQuotePlanning.calculate → GoodsEconomicPricing/GoodsParticipantFunding/GoodsParticipantPolicies → PersistentTrade.Quote → TradeOwnerState. Preserve shared pricing/funding/static StockTargetDemand.target.

Before deleting the three classes and their last BakeryPartialBatchTest.fixture/ProductionProcessFixture dependencies, preserve two gaps:

1. Direct GoodsParticipantFunding.immediateAlternative classification on explicit GoodsParticipantView: food may use immediate emergency funding; ingredient with inherited CONSUMPTION_DEADLINE must not. Existing EconomicPurchaseFundingTest checks supplied emergency quantity, not essential commodity classification. Port actual donor immediateConsumptionFundingDoesNotLeakIntoInheritedIngredientDeadlines.
2. Extend GroupTradeJourneyTest.consentedTwoParcelMissionRestoresBetweenOwnersAndClosesGoodsMoneyAndParticipants AFTER accepted seller/resource/finance commitments: publish different intents/prices, codec, keep agreement/funds/resource obligation, finish settlement at old agreement price. Existing consent negatives are before admission and do not cover this. Merge two old repricing/withdrawal tests into this scenario. Adviser followup locating exact existing insertion point pending.

Other13 are retired global world/order/price-history/job/baker compositions with current owner replacements. In particular active integration does not consume old MarketPriceHistory: current lastSale empty; do not restore it for tests. Current quote discovery may query at a prospective ceiling without authorizing purchase, so old cash0→noBUY rule is not universal. Shared public market must remain. Existing current TradeJourney/GroupTradeJourney/TradeExchangeContinuation protect real money/custody and settlement.

| Baseline | Method | Proposal |
|---|---|---|
| T0564 | threeIngredientsMakeOneProductThroughRealColdJobAndWalSteps | DELETE |
| T1107 | actualRecurringMinerQuoteRecoversFromCheapHistoryWithoutMintingMoneyOrContracts | DELETE |
| T1108 | releasedExistingStockDoesNotInheritTheCostOfReplacementProduction | DELETE |
| T1109 | immediateConsumptionFundingDoesNotLeakIntoInheritedIngredientDeadlines | MERGE |
| T1110 | priceDiscoveryUsesCurrentUncommittedFundedQuotesWithoutStartingTransport | DELETE |
| T1111 | aSmallBudgetKeepsInterestInCheaperPartialOffersWithoutInventingFunds | DELETE |
| T1112 | activeContractAndReservedStockCannotBeErasedAtPublication | DELETE |
| T1113 | buyerCeilingDoesNotAuthorizeAMidpointInsteadOfTheSellersAsk | DELETE |
| T1114 | onlyAcceptedGoodsEnterPriceHistoryAndRetirementRetainsTheirPrice | DELETE |
| T1115 | ordinaryReviewPersistsCurrentPricesAndRejectsStaleOrRepeatedEnvelope | DELETE |
| T1116 | withdrawingUnmatchedRemainderCannotChangeReservedGoodsMoneyOrAcceptedTerms | MERGE |
| T1117 | repricingPartialOrderRetainsItsCommittedTermsAcrossRecoveryAndSettlement | MERGE |
| T1810 | targetBalancesCommittedSupplyWithoutReplacingCapacityOrAcceptingInvalidValues | DELETE |
| T1811 | enoughBreadRefusesNewBatchesAndPlayerWithdrawalReopensTheSamePolicy | DELETE |
| T1812 | activeBakeryOutputCountsBeforeRecipeAndOnlyOnceAfterRecipeThenFinishesDespiteFullReserve | DELETE |
| T1813 | miningStockAtSiteInHandAndAtDepotCountsOnceWhileOtherOwnersStockDoesNot | DELETE |
