import subprocess as sp,csv,os,re,sys
rev='06c7e43595b49c15d16f78e4a9034a3965341a1a'
def git(*args):return sp.check_output(['git','-C',os.environ['i'],*args],text=True)
files=git('ls-tree','-r','--name-only',rev,'--','.').splitlines()
groups={
'host':'PaleMirrorEvents FrontierV3ServerLifecycle FrontierV3PersistentHosts FrontierV3PersistentHost FrontierV3ResidentEconomy FrontierV3DueQueue FrontierV3ReadyResults FrontierV3LocalReady FrontierV3PreparationPump FrontierV3PhysicalTransitionBudget FrontierV3SafeReviewDeadline FrontierV3ReviewWakeup FrontierV3SecurityOwners FrontierV3ResidentOwners',
'owners':'PersistentCultivation PersistentResidentAuthority PersistentBodyOwner PersistentResourceStock PersistentProductionStation PersistentSettlementEconomy PersistentSettlementActivity PersistentLogistics PersistentExtraction PersistentForestry PersistentExactEquipment PersistentTrade PersistentTransport PersistentFinance PersistentClinical FieldWorkRules ResidentAuthorityRules ResourceStockRules ExactEquipmentRules',
'time':'SimulationCalendar SettlementDailySchedule WorkProgress TimedKnownRoute ProductionStationClock ResidentNutrition CultivationGrowth KeyedRandom PreparationSliceBudget',
'plan':'FrontierV3OwnedManufacturing FrontierV3OwnedProductionAllocation FrontierV3ResidentStaffing OwnedProductionDemand BatchProductionSchedule BatchPortfolioPlanning EquipmentWearValuation ProductionPlanningEvidence ProductionPlanningContinuation ProductionRemainder ProductionMaterialContinuation ProductionMaterialProgramme SettlementProductionPlanning SettlementProductionReview',
'field':'FrontierV3OwnedFieldWork FrontierV3OwnedCultivation FrontierV3OwnedFieldEffect CultivationWorkReview CultivationStart OwnedFieldColdWork CultivationWorkload',
'mine':'FrontierV3OwnedMiningWork FrontierV3OwnedMiningEffect MiningProductionRequests MiningWorkReview OwnedMiningWork OwnedWorkEffect MiningSurface ExtractionColdWork',
'wood':'FrontierV3OwnedForestryWork FrontierV3OwnedForestryEffect ForestryColdWork ForestryWorkReview OwnedForestryWork ForestrySurface',
'movement':'FrontierV3OwnedLogistics FrontierV3OwnedLogisticsPlanning LogisticsReview FrontierV3FollowingApproach FrontierV3OwnedBodyTravel ActorBodyOwnerState ActorBodyOwnerEvent',
'production':'FrontierV3OwnedProductionStations FrontierV3OwnedProductionPlanning ProductionStationReview ProductionMaintenanceReview ProductionEquipmentReview StationStockCold FrontierV3OwnedEquipmentTransactions',
'life':'FrontierV3OwnedMealPlanning SettlementMealReview ResidentBehaviourReview FrontierV3OwnedResidentBehaviour',
'checkpoint':'FrontierV3CheckpointData FrontierV3CheckpointStop FrontierV3NavigationCheckpoint CultivationOwnerCodec ExtractionOwnerCodec LogisticsOwnerCodec ResourceStockCodec ProductionStationOwnerCodec ExactEquipmentOwnerCodec ActorBodyOwnerCodec ResidentAuthorityCodec SettlementEconomyCodec',
'tests':'FrontierArchitectureTest OwnedProductionDemandTest ProductionStationOwnerTest MiningProductionContractTest WorkProgressTest ResidentNutritionNeedTest SettlementMealConsequenceTest FrontierV3DueQueueTest FrontierV3LocalReadyTest FrontierV3ReviewWakeupTest'}
w=csv.writer(sys.stdout,lineterminator='\n');w.writerow(['area','class','path','lines','minecraft_refs','pekko_refs','getGameTime_calls','wallclock_calls'])
for g,names in groups.items():
 for name in names.split():
  paths=[p for p in files if p.endswith('/'+name+'.java')]
  if len(paths)!=1:print(name,paths,file=sys.stderr);continue
  p=paths[0];s=git('show',rev+':./'+p)
  w.writerow([g,name,p,len(s.splitlines()),*[len(re.findall(x,s)) for x in [r'net\.(?:minecraft|neoforged)\.',r'org\.apache\.pekko\.',r'getGameTime\(',r'System(?:::|\.)(?:nanoTime|currentTimeMillis)']]])
