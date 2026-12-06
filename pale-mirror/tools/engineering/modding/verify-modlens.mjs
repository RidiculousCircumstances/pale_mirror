#!/usr/bin/env node
// Optional integration check against the configured real immutable snapshot.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { homedir } from 'node:os';
import { join, dirname } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const config = JSON.parse(readFileSync(process.env.PM_MODLENS_CONFIG ?? join(homedir(), '.config/pale-mirror-tools/modlens.json'), 'utf8'));
const key = readFileSync(config.keyFile, 'utf8').trim();
const upstream = createRequire(join(config.packageRoot, 'package.json'));
const { Client } = await import(pathToFileURL(upstream.resolve('@modelcontextprotocol/sdk/client/index.js')).href);
const { StdioClientTransport } = await import(pathToFileURL(upstream.resolve('@modelcontextprotocol/sdk/client/stdio.js')).href);
const client = new Client({ name: 'pm-modlens-integration-check', version: '1.0.0' });
const transport = new StdioClientTransport({
  command: process.execPath,
  args: [join(dirname(fileURLToPath(import.meta.url)), 'modlens.mjs'), '--mcp'],
  stderr: 'pipe',
});
const checks = [];
async function call(args) {
  const response = await client.callTool({ name: 'pm_modlens_project', arguments: args });
  assert(!JSON.stringify(response).includes(key), 'private key leaked in tool result');
  assert(!response.isError, 'read query failed');
  return JSON.parse(response.content.find(c => c.type === 'text').text);
}
try {
  await client.connect(transport);
  const { tools } = await client.listTools();
  assert.deepEqual(tools.map(t => t.name), ['pm_modlens_project']);
  assert(!JSON.stringify(tools).includes('projectKey'));
  checks.push('MCP initialize/tools-list; private key absent from schema');
  const info = await call({ action: 'info' });
  assert.equal(info.snapshot.environmentId, config.environmentId);
  assert(JSON.stringify(info.result).includes('1.21.1'));
  checks.push('actual immutable Minecraft 1.21.1 environment');
  const classes = await call({ action: 'classes', query: 'PathNavigation', limit: 20 });
  assert(classes.result.classes.some(c => c.name === 'net/minecraft/world/entity/ai/navigation/PathNavigation'));
  const source = await call({ action: 'source', className: 'net.minecraft.world.entity.ai.navigation.PathNavigation', startLine: 225, maxLines: 50 });
  assert.equal(source.result.origin, 'gradle-sources');
  assert(source.result.source.includes('getBbWidth'));
  checks.push('prepared NeoForge source: width-sensitive native waypoint arrival');
  const members = await call({ action: 'members', className: 'net.minecraft.world.entity.ai.navigation.PathNavigation' });
  assert(JSON.stringify(members.result).includes('createPath'));
  checks.push('real binary member inspection');
  const denied = await client.callTool({ name: 'pm_modlens_project', arguments: { action: 'upload_begin' } });
  assert(denied.isError);
  assert(!JSON.stringify(denied).includes(key));
  checks.push('upload rejected; no key in success/error output');
  console.log(JSON.stringify({ status: 'PASS', environmentId: config.environmentId, checks }, null, 2));
} finally {
  await client.close();
  await transport.close();
}
