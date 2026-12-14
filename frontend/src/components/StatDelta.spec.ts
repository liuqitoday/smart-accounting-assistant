import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import StatDelta from './StatDelta.vue'

describe('结余变化按金额比较', () => {
  it.each([
    [-4320, -1670, '少亏 ¥2,650.00', 'up'],
    [-1, -2, '多亏 ¥1.00', 'down'],
    [-1, 0, '收支持平，增加 ¥1.00', 'up'],
    [-1, 2, '转为结余，增加 ¥3.00', 'up'],
    [0, -1, '多亏 ¥1.00', 'down'],
    [0, 0, '持平', 'neutral'],
    [0, 1, '增加 ¥1.00', 'up'],
    [1, -1, '转为赤字，减少 ¥2.00', 'down'],
    [1, 0, '收支持平，减少 ¥1.00', 'down'],
    [1.01, 1, '减少 ¥0.01', 'down']
  ] as const)('上期 %s，本期 %s', (previousBalance, current, text, direction) => {
    const wrapper = mount(StatDelta, { props: { previousBalance, current } })
    expect(wrapper.text()).toContain(text)
    expect(wrapper.classes()).toContain(`delta-${direction}`)
  })

  it('收支连续两期为零显示持平', () => {
    expect(mount(StatDelta, { props: { current: '0', pct: null } }).text()).toContain('持平')
    expect(mount(StatDelta, { props: { current: '1', pct: null } }).text()).toContain('新增')
  })
})
