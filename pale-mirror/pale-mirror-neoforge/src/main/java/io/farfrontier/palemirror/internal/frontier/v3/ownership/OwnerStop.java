package io.farfrontier.palemirror.internal.frontier.v3.ownership;

/** Ordinary ES command: stop only after current persistence and preceding commands.
 * Not a distributed snapshot barrier; retained peer obligations recover normally.
 */
public enum OwnerStop implements PersistentBodyOwner.Command,
        PersistentCombat.Command,
        PersistentEncounter.Command,
        PersistentExactEquipment.Command,
        PersistentResidentAuthority.Command,
        PersistentResourceStock.Command,
        PersistentProductionStation.Command,
        PersistentLandUse.Command,
        PersistentCultivation.Command,
        PersistentClinical.Command,
        PersistentResidentBehaviour.Command,
        PersistentLogistics.Command,
        PersistentFinance.Command,
        PersistentTrade.Command,
        PersistentTransport.Command,
        PersistentExtraction.Command, PersistentForestry.Command,
        PersistentSettlementEconomy.Command,
        PersistentSettlementActivity.Command,
        PersistentSettlementSecurity.Command,
        PersistentWorldRegistration.Command {
    INSTANCE
}
