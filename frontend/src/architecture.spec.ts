import { readdirSync, readFileSync, statSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'

/**
 * 前端规范守卫：把已经收敛的"唯一实现"变成可执行约束，防止后续开发重新
 * 引入影子实现。规则对应 utils/format.ts、utils/localState.ts 的所有权。
 */
// vitest 在 frontend/ 下运行；源码根目录即 frontend/src。
const SRC = join(process.cwd(), 'src')

function sourceFiles(dir = SRC): string[] {
  const files: string[] = []
  for (const entry of readdirSync(dir)) {
    const full = join(dir, entry)
    if (statSync(full).isDirectory()) files.push(...sourceFiles(full))
    else if (/\.(ts|vue)$/.test(entry) && !entry.endsWith('.spec.ts')) files.push(full)
  }
  return files
}

const ALLOWED: Record<string, string[]> = {
  // 货币千分位格式化只能出现在 format.ts。
  "toLocaleString('zh-CN'": ['utils/format.ts'],
  // 活动账本存储键只能由 localState 读写。
  "localStorage.getItem('activeLedgerId')": ['utils/localState.ts'],
  "localStorage.setItem('activeLedgerId'": ['utils/localState.ts'],
  // 图表序列色板只在 chartTheme 定义。
  'chartPalette': ['utils/chartTheme.ts', 'utils/format.spec.ts']
}

describe('前端架构守卫', () => {
  const files = sourceFiles()

  it('能扫描到源码文件', () => {
    expect(files.length).toBeGreaterThan(50)
  })

  for (const [pattern, allowed] of Object.entries(ALLOWED)) {
    it(`「${pattern}」只出现在 ${allowed.join('、')}`, () => {
      const offenders = files
        .filter(file => !allowed.some(prefix => file.endsWith(prefix)))
        .filter(file => readFileSync(file, 'utf8').includes(pattern))
        .map(file => file.replace(SRC, ''))
      expect(offenders).toEqual([])
    })
  }

  it('模板不手写货币符号，统一走 formatMoney/formatSignedMoney', () => {
    const offenders = files
      .filter(file => file.endsWith('.vue'))
      .filter(file => /¥\{\{/.test(readFileSync(file, 'utf8')))
      .map(file => file.replace(SRC, ''))
    expect(offenders).toEqual([])
  })

  it('模板不手写收支符号，统一走 amountSign/formatSigned*', () => {
    const offenders = files
      .filter(file => file.endsWith('.vue'))
      .filter(file => /=== 'INCOME' \? '\+'/.test(readFileSync(file, 'utf8')))
      .map(file => file.replace(SRC, ''))
    expect(offenders).toEqual([])
  })
})