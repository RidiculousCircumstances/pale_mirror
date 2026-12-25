import test from 'node:test';
import assert from 'node:assert/strict';
import {mkdtemp,mkdir,writeFile,readFile,rm} from 'node:fs/promises';
import {dirname,resolve,join} from 'node:path';
import {fileURLToPath} from 'node:url';
import {validateEmissionCrashTarget,runEmissionCrash} from '../src/run-ranged-emission-crash.mjs';
const project=resolve(dirname(fileURLToPath(import.meta.url)),'../../..'),build=join(project,'build');
const target={runtime:build,sourceFile:join(build,'source.json'),pidFile:join(build,'pid'),clientLog:join(build,'client.log'),
  clientManifest:join(build,'client.json'),databaseId:'1'.repeat(64),databaseTask:'explicit-test',output:join(build,'proof.json')};

test('a fault target cannot abbreviate a database identity or overwrite evidence outside build',()=>{
  assert.throws(()=>validateEmissionCrashTarget({...target,databaseId:'postgres'}),/Exact task PostgreSQL/);
  assert.throws(()=>validateEmissionCrashTarget({...target,output:join(project,'proof.json')}),/build-local/);
  assert.throws(()=>validateEmissionCrashTarget({...target,runtime:'.'}),/absolute/);
});

test('a real process without the declared native nonce is refused before any database or kill operation',async()=>{
  await mkdir(build,{recursive:true});const dir=await mkdtemp(join(build,'emission-admission-'));
  try {
    const sourceFile=join(dir,'source.json'),pidFile=join(dir,'pid'),output=join(dir,'proof.json');
    await writeFile(sourceFile,JSON.stringify({run:'00000000-0000-4000-8000-000000000000',world:'isolated-test',source:{sha256:'a'.repeat(64)}}));
    await writeFile(pidFile,String(process.pid));
    await assert.rejects(runEmissionCrash({...target,runtime:process.cwd(),sourceFile,pidFile,output}),/Wrong task native PID/);
    await assert.rejects(readFile(output),{code:'ENOENT'});
  }finally{await rm(dir,{recursive:true});}
});
