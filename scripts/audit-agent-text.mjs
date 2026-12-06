#!/usr/bin/env node
/**
 * Reproducible inventory for repository-facing Markdown and rule files.
 * This deliberately scopes the scan to tracked files so dependencies and
 * generated artifacts cannot inflate the context audit.
 */
import { execFileSync } from 'node:child_process'
import { readFileSync, statSync, writeFileSync } from 'node:fs'
import { resolve } from 'node:path'

const root = resolve(import.meta.dirname, '..')
const tracked = execFileSync('git', ['ls-files'], { cwd: root, encoding: 'utf8' })
  .trim()
  .split('\n')
  .filter(Boolean)

const patterns = [
  /(^|\/)(AGENTS|CLAUDE|GEMINI|CONTRIBUTING)\.md$/i,
  /(^|\/)(SKILL|README|.*\.md|.*\.mdc|.*\.rules)$/i,
  /(^|\/)(\.cursor|\.windsurf|\.clinerules)(\/|$)/i,
]
// Audit artifacts describe the inventory and should not recursively inflate it.
const files = tracked
  .filter(file => !file.startsWith('docs/audit/'))
  .filter(file => patterns.some(pattern => pattern.test(file)))
const inventory = files.map(file => {
  const bytes = statSync(resolve(root, file)).size
  const text = readFileSync(resolve(root, file), 'utf8')
  const isAgentInstruction = /(^|\/)(AGENTS|CLAUDE|GEMINI|SKILL)\.md$|(^|\/)(\.cursor|\.windsurf|\.clinerules)(\/|$)/i.test(file)
  const kind = isAgentInstruction ? 'agent-facing instruction' : 'product/contributor documentation'
  return { file, bytes, kind, lines: text.split(/\r?\n/).length }
})

const output = {
  scope: 'git-tracked Markdown, skill, and editor-rule files',
  agentInstructionFiles: inventory.filter(item => item.kind === 'agent-facing instruction'),
  documentationFiles: inventory.filter(item => item.kind === 'product/contributor documentation'),
  totalBytes: inventory.reduce((sum, item) => sum + item.bytes, 0),
}

const destination = process.argv[2]
if (destination) {
  writeFileSync(resolve(root, destination), `${JSON.stringify(output, null, 2)}\n`)
} else {
  process.stdout.write(`${JSON.stringify(output, null, 2)}\n`)
}
