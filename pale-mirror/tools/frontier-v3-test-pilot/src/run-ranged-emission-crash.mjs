import {readFile,writeFile,open,mkdir,readlink,stat} from 'node:fs/promises';
import {setTimeout} from 'node:timers/promises';
import {execFile as execute} from 'node:child_process';
import {promisify,parseArgs} from 'node:util';
import {resolve,dirname,relative,isAbsolute,join} from 'node:path';
import {fileURLToPath} from 'node:url';
import {serverCommand,parseServerDiagnostic} from './live-server-rcon.mjs';
import {createCrashController} from './crash-controller.mjs';
const executeFile=promisify(execute);
const execFile=(command,args)=>executeFile(command,args,{timeout:10000,maxBuffer:1048576});
const project=resolve(dirname(fileURLToPath(import.meta.url)),'../../..');

export function validateEmissionCrashTarget(target,build=join(project,'build')) {
 for(const key of ['runtime','sourceFile','pidFile','clientLog','clientManifest','output'])
  if(typeof target[key]!=='string'||!isAbsolute(target[key]))throw Error('Explicit absolute fault target paths required: '+key);
 const output=relative(build,resolve(target.output));
 if(!output||output.startsWith('..')||isAbsolute(output)||!target.output.endsWith('.json'))throw Error('Fault output must be a new build-local JSON receipt');
 if(!/^[a-f0-9]{64}$/.test(target.databaseId??'')||!/^[-a-z0-9_]{1,96}$/.test(target.databaseTask??''))throw Error('Exact task PostgreSQL ID/label required');
 return target;
}

/** Reuses the ordinary pilot, native executor, PostgreSQL and exact crash controller. */
export async function runEmissionCrash(target) {
 const {runtime,sourceFile,pidFile,clientLog,clientManifest,databaseId,databaseTask,output}=validateEmissionCrashTarget(target);
 const declared=JSON.parse(await readFile(sourceFile,'utf8'));
 if(!/^[a-f0-9-]{36}$/.test(declared.run??'')||!/^[-a-zA-Z0-9_]{1,128}$/.test(declared.world??'')
   ||!/^[a-f0-9]{64}$/.test(declared.source?.sha256??''))throw Error('Invalid declared server identity');
 const source={run:declared.run,world:declared.world,source:{sha256:declared.source.sha256}};
 const pid=Number(await readFile(pidFile,'utf8'));
 if(!Number.isSafeInteger(pid)||pid<=1||!(await readFile(`/proc/${pid}/cmdline`,'utf8')).split('\0').includes('-Dpale_mirror.frontier_v3.pilot.run_id='+source.run)
   ||resolve(await readlink(`/proc/${pid}/cwd`))!==resolve(runtime))throw Error('Wrong task native PID/nonce/runtime');
 const properties=join(runtime,'server.properties');
 if((await readFile(properties,'utf8')).match(/^level-name=(.+)$/m)?.[1]!==source.world)throw Error('Wrong task native world');
 await mkdir(dirname(output),{recursive:true});
 const reservation=await open(output,'wx');await reservation.close();
 await writeFile(output,JSON.stringify({schema:1,status:'FAILED',phase:'database_admission',source,pid,database:databaseId,startedAt:new Date().toISOString()},null,2)+'\n');
 const id=databaseId;
 const inspect=()=>execFile('docker',['inspect','--format','{{.Id}}|{{.State.Running}}|{{.State.Paused}}|{{index .Config.Labels "pale-mirror.task"}}',id]);
 if((await inspect()).stdout.trim()!==`${id}|true|false|${databaseTask}`)throw Error('wrong/unavailable task database');
 const receipt={scope:'Actual native emission with paused PostgreSQL, saved native witnesses, exact nonce PID crash; no canonical row edits',source,pid,database:id,status:'FAILED',startedAt:new Date().toISOString()};
 const actor=async actorId=>parseServerDiagnostic(await serverCommand(properties,'pale_mirror v3 inspect actor '+actorId,{timeoutMs:3000}),'actor',actorId);
 const raw=(uuid,field)=>serverCommand(properties,`execute in pale_mirror:frontier_graybox run data get entity ${uuid} ${field}`,{timeoutMs:3000});
 let pauseRequested=false,killed=false,interrupted=false;
 const interrupt=()=>{interrupted=true;};process.on('SIGINT',interrupt);process.on('SIGTERM',interrupt);
 try {
  const deadline=Date.now()+240000;let ready;
  while(Date.now()<deadline){
   if(interrupted)throw Error('fault controller interrupted before crash');
   if(await readFile(clientManifest).then(()=>true,()=>false))throw Error('producer ended before fault');
   if(await stat(clientLog).then(value=>value.size>32*1024*1024,()=>false))throw Error('client log exceeds fault observation bound');
   const log=await readFile(clientLog,'utf8').catch(()=>'');
   const match=log.match(/PMV3_PILOT_SUBJECT_BOUND (\{[^\n]+\})/);
   if(match){
    receipt.binding??=JSON.parse(match[1]);
    const current=await actor(receipt.binding.actorId);receipt.lastObserved=current;
    if(current.combatPending&&current.combatRangedPhase==='READY'&&current.combatRangedNativePreparation?.clear===true
       &&current.guardOwnedArrows===32&&current.guardNativeArrows===32&&current.guardWeaponDamage===0){ready=current;break;}
   }
   await setTimeout(50);
  }
  if(!ready)throw Error('bounded paired/native preparation was not reached');
  receipt.prepared=ready;receipt.preparationMarker=await raw(ready.entityUuid,'NeoForgeData.pm_v3_crossbow_preparation');
  const preparedOwner=/owner:\s*"([a-z0-9:_-]+)"/.exec(receipt.preparationMarker)?.[1];
  const preparedOrdinal=Number(/ordinal:\s*(\d+)L?/.exec(receipt.preparationMarker)?.[1]);
  const preparedStart=Number(/start:\s*(\d+)L?/.exec(receipt.preparationMarker)?.[1]);
  if(!preparedOwner||preparedOrdinal!==ready.combatLastAttempt||preparedStart!==ready.combatRangedNativePreparation.startedAt)
    throw Error('native preparation witness is unavailable or does not match the bound diagnostic; no fault permitted');
  pauseRequested=true;await execFile('docker',['pause',id]);receipt.pausedAt=new Date().toISOString();console.log('exact task PG paused after paired/native preparation');
  const shotDeadline=Date.now()+12000;let emitted;
  while(Date.now()<shotDeadline){
   if(interrupted)throw Error('fault controller interrupted before crash');
   const current=await actor(receipt.binding.actorId);receipt.lastObserved=current;
   if(current.guardOwnedArrows!==32||current.combatLastAttempt!==ready.combatLastAttempt)throw Error('lost the exact canonical pre-ack boundary');
   if(current.guardNativeArrows===31&&current.combatRangedNativePreparation===null&&current.combatPending&&current.combatRangedPhase==='READY'){emitted=current;break;}
   await setTimeout(50);
  }
  if(!emitted)throw Error('native effect did not occur while its canonical ack was blocked');
  receipt.emitted=emitted;
  receipt.native={inventory:await raw(ready.entityUuid,'pmv3_indexed_pockets'),hands:await raw(ready.entityUuid,'HandItems'),
   emission:await raw(ready.entityUuid,'NeoForgeData.pm_v3_crossbow_emission'),operations:await raw(ready.entityUuid,'NeoForgeData.pm_v3_operation_receipts')};
  const owner=/owner:\s*"([a-z0-9:_-]+)"/.exec(receipt.native.emission)?.[1];
  const ordinal=Number(/ordinal:\s*(\d+)L?/.exec(receipt.native.emission)?.[1]);
  if(owner!==preparedOwner||ordinal!==preparedOrdinal||!/minecraft:damage"?:\s*1/.test(receipt.native.hands))throw Error('native emission/weapon witness mismatched');
  receipt.saved=await serverCommand(properties,'save-all flush',{timeoutMs:10000});
  const verified=await actor(receipt.binding.actorId);receipt.afterSave=verified;
  if(verified.entityUuid!==ready.entityUuid||verified.bodyEpoch!==ready.bodyEpoch||verified.combatLastAttempt!==ordinal
     ||verified.guardOwnedArrows!==32||verified.guardNativeArrows!==31||!verified.combatPending||verified.combatRangedPhase!=='READY')throw Error('fault boundary moved during native save');
  if(!(await readFile(`/proc/${pid}/cmdline`,'utf8')).split('\0').includes('-Dpale_mirror.frontier_v3.pilot.run_id='+source.run))throw Error('task PID changed');
  if(interrupted)throw Error('fault controller interrupted before crash');
  const boundary='physical_effect_visible_before_typed_observation',payloadType='frontier.owned_ranged_native_emitted';
  const controller=createCrashController({runId:source.run,serverPid:pid,boundary,owner,payloadType,expectedAuthorityEpoch:ready.bodyEpoch});
  receipt.crash=controller.fire({runId:source.run,boundary,owner,payloadType,authorityEpoch:verified.bodyEpoch});killed=true;receipt.killedAt=new Date().toISOString();
  for(let n=0;n<100;n++){if(!await readFile(`/proc/${pid}/cmdline`).then(()=>true,()=>false))break;await setTimeout(50);}
  if(await readFile(`/proc/${pid}/cmdline`).then(()=>true,()=>false))throw Error('native task did not exit after exact crash');
  receipt.status='INTERRUPTED_AT_BOUNDARY';console.log('exact native PID killed with saved native emission and canonical ack blocked');
 } catch(error){receipt.error=error.message;}
 finally {
  try {
   if(pauseRequested&&(await inspect()).stdout.trim()===`${id}|true|true|${databaseTask}`){
    await execFile('docker',['unpause',id]);receipt.resumedAt=new Date().toISOString();
   }
   receipt.databaseResumed=(await inspect()).stdout.trim()===`${id}|true|false|${databaseTask}`;
  }catch(error){receipt.databaseResumed=false;receipt.cleanupError=error.message;}
  if(!killed)await serverCommand(properties,'stop',{timeoutMs:3000}).catch(error=>{receipt.stopError=error.message;});
  process.removeListener('SIGINT',interrupt);process.removeListener('SIGTERM',interrupt);
  receipt.finishedAt=new Date().toISOString();await writeFile(output,JSON.stringify(receipt,null,2)+'\n');
 }
 if(receipt.status!=='INTERRUPTED_AT_BOUNDARY'||!receipt.databaseResumed)throw Error(receipt.error??'fault cleanup failed');
 return receipt;
}

async function main() {
 const names=['runtime','source-file','pid-file','client-log','client-manifest','database-id','database-task','output'];
 const {values}=parseArgs({options:Object.fromEntries(names.map(key=>[key,{type:'string'}])),allowPositionals:false,strict:true});
 const target=Object.fromEntries(names.map(key=>[key.replace(/-([a-z])/g,(_,letter)=>letter.toUpperCase()),values[key]]));
 const receipt=await runEmissionCrash(target);
 console.log(JSON.stringify({status:receipt.status,actor:receipt.binding.actorId,output:target.output}));
}
if(process.argv[1]&&resolve(process.argv[1])===fileURLToPath(import.meta.url))main().catch(error=>{console.error(error.message);process.exitCode=1;});
