import csv,pathlib,re
sets={'pop':[],'linked':[],'control':[]}
for r in csv.DictReader(open(pathlib.Path(__file__).parent/'tests.tsv'),delimiter='\t'):
 p=r['path']
 if not p.startswith('pale-mirror-frontier/') or r['scope']!='test' or not int(r['methods']):continue
 c=p.split('/java/')[1][:-5].replace('/','.')
 if "EconomicResourceAllocationTest" in p:g="control"
 elif "population" in r['flags'] or re.search('InitialResidentOwnership|FrontierGrayboxPlanTest|PopulationMigration|HumanPopulation|MedicalEvacuation|ActorIdentityDeclarations',p):g='pop'
 elif re.search(r'\b(ResourceSiteHarvestProcessTest|FrontierResourceSiteHarvestFixture|ProductionProcessTest|GoodsTradeTest)\.',open(p).read()):g='linked'
 elif '/model/ownership/' in p and int(r['methods'])<12:g='control'
 else:continue
 sets[g].append(c.replace("ProductionProcessTestLifecycleTest","ProductionProcessLifecycleTest"))
for k,l in sets.items():open(k+'.list','w').writelines(x+'\n' for x in sorted(l))
