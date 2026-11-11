import test from 'node:test';
import assert from 'node:assert/strict';
import { reviewNativeMeleeProgress } from '../src/review-native-melee-progress.mjs';
const actor='resident:subject', player='player';
function fixture({ otherReply=false, stopped=false }={}) {
  const rows=[{kind:'capture_start',capture:'fixture',player},
    {kind:'damage_applied',observedNanos:0,source:{uuid:player},target:{actor}}];
  for(let tick=0;tick<100;tick++) {
    rows.push({kind:'position',serverTick:tick,observedNanos:tick*50e6,dimension:'world',body:{actor,x:stopped?0:tick*.1,z:0,alive:true}});
    rows.push({kind:'position',serverTick:tick,observedNanos:tick*50e6,dimension:'world',body:{uuid:player,x:30,z:0,alive:true}});
  }
  for(let i=0;i<2;i++)rows.push({kind:'damage_applied',observedNanos:(101+i)*50e6,source:{actor:otherReply?'resident:peer':actor},target:{uuid:player},damage:1});
  rows.push({kind:'capture_end',complete:true,dataLoss:false,exportLimit:false,expectedEvents:rows.length-1,writtenEvents:rows.length-1});
  return rows;
}
test('a different guard cannot discharge the exact actors reply obligation',()=>{
  assert.equal(reviewNativeMeleeProgress(fixture({otherReply:true}),{actor}).status,'FAIL');
});
test('two hits and endpoint movement do not hide a sustained stationary interval',()=>{
  const result=reviewNativeMeleeProgress(fixture({stopped:true}),{actor});assert.equal(result.status,'FAIL');assert.equal(result.stops.length,1);
});
test('missing rows or an interrupted recorder cannot establish progress',()=>{
  const rows=fixture();rows.at(-1).writtenEvents--;assert.throws(()=>reviewNativeMeleeProgress(rows,{actor}),/lossless/);
  const complete=fixture();complete.at(-1).dataLoss=true;assert.throws(()=>reviewNativeMeleeProgress(complete,{actor}),/lossless/);
});
test('an independently moving exact subject with its own replies has positive evidence',()=>{
  assert.equal(reviewNativeMeleeProgress(fixture(),{actor}).status,'PASS');
});
