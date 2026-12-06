#!/usr/bin/env node
// Thin local adapter: upstream ModLens owns indexing, source and bytecode queries.
// Keep its project capability key out of agent arguments and transcripts.
import { readFileSync } from 'node:fs';
import { homedir } from 'node:os';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import { createRequire } from 'node:module';

const configPath = process.env.PM_MODLENS_CONFIG ?? join(homedir(), '.config/pale-mirror-tools/modlens.json');
const config = JSON.parse(readFileSync(configPath, 'utf8'));
const installed = JSON.parse(readFileSync(join(config.packageRoot, 'package.json'), 'utf8'));
if (installed.name !== '@creeperhost/modlens-mcp' || installed.version !== config.version) {
  throw new Error('ModLens package identity changed; review and update the pinned configuration.');
}
if (!/^[a-f0-9]{64}$/.test(config.environmentId)) throw new Error('Missing immutable ModLens environmentId');
process.env.MODLENS_CACHE_ROOT = config.cacheRoot;
process.env.JAVA_HOME = config.javaHome;
const projectKey = readFileSync(config.keyFile, 'utf8').trim();
if (!/^[a-f0-9]{64}$/.test(projectKey)) throw new Error('Invalid local ModLens key file');
const upstream = createRequire(join(config.packageRoot, 'package.json'));
const { z } = await import(pathToFileURL(upstream.resolve('zod')).href);
const { projectAction } = await import(pathToFileURL(join(config.packageRoot, 'dist/tools/project.js')).href);
const shape = {
  action: z.enum(['info', 'classes', 'source', 'search', 'members', 'bytecode']),
  className: z.string().max(500).optional(),
  query: z.string().max(500).optional(),
  offset: z.number().int().min(0).optional(),
  limit: z.number().int().min(1).max(100).optional(),
  startLine: z.number().int().min(1).optional(),
  maxLines: z.number().int().min(1).max(400).optional(),
};
const request = z.object(shape).strict();
async function query(input) {
  const args = request.parse(input);
  const result = await projectAction({
    limit: 20, maxLines: 100, ...args, projectKey, environmentId: config.environmentId,
  });
  return {
    snapshot: {
      environmentId: config.environmentId, exportedFrom: config.projectRoot,
      sourceHeadAtExport: config.sourceHeadAtExport,
      scope: 'Immutable compile dependencies, not current project source or runtime mixin state. Re-export after input changes.',
    },
    result,
  };
}
function safeError(error) {
  return String(error?.message ?? error).split(projectKey).join('[redacted]').slice(0, 2000);
}
if (process.argv[2] === '--mcp') {
  const { McpServer } = await import(pathToFileURL(upstream.resolve('@modelcontextprotocol/sdk/server/mcp.js')).href);
  const { StdioServerTransport } = await import(pathToFileURL(upstream.resolve('@modelcontextprotocol/sdk/server/stdio.js')).href);
  const server = new McpServer({ name: 'pale-mirror-modlens', version: '1.0.0' });
  server.registerTool('pm_modlens_project', {
    title: 'Pale Mirror compile-environment source inspection',
    description: 'Read the pinned real NeoForge compile snapshot via ModLens. info: provenance; classes: class lookup; source: bounded source; members/bytecode: binary inspection; search: supplied/cached sources only. Does not inspect live Minecraft or current uncompiled source. No credentials or snapshot paths needed.',
    inputSchema: shape,
    annotations: { readOnlyHint: true, destructiveHint: false, openWorldHint: false },
  }, async (args) => {
    try { return { content: [{ type: 'text', text: JSON.stringify(await query(args)) }] }; }
    catch (error) { return { isError: true, content: [{ type: 'text', text: safeError(error) }] }; }
  });
  await server.connect(new StdioServerTransport());
} else if (process.argv[2] === '--query' && process.argv[3]) {
  try { console.log(JSON.stringify(await query(JSON.parse(process.argv[3])), null, 2)); }
  catch (error) { console.error(safeError(error)); process.exitCode = 1; }
} else {
  console.error('Usage: node modlens.mjs --mcp | --query \'{"action":"classes","query":"PathNavigation"}\'');
  process.exitCode = 2;
}
