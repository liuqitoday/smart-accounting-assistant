import { DOMWrapper, mount } from '@vue/test-utils'
import { defineComponent, h, nextTick, ref } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { closeModalsForNavigation } from '@/utils/modalHistory'
import { isModalScrollLocked } from '@/utils/modalScrollLock'
import CategorySelector from './CategorySelector.vue'
import UiModal from './UiModal.vue'

let reducedMotion = false
const mounted: ReturnType<typeof mount>[] = []

beforeEach(() => {
  reducedMotion = false
  window.history.replaceState({}, '')
  vi.stubGlobal('matchMedia', (query: string) => ({ matches: reducedMotion && query === '(prefers-reduced-motion: reduce)' }))
  vi.spyOn(window, 'scrollTo').mockImplementation(() => {})
})
afterEach(() => {
  mounted.splice(0).forEach(wrapper => wrapper.unmount())
  closeModalsForNavigation()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

function render() {
  const model = ref(false)
  const host = mount(defineComponent({
    setup: () => () => [
      h('button', { onClick: () => { model.value = true } }, '打开'),
      h(UiModal, {
        title: '记一笔', modelValue: model.value, variant: 'record', keepMounted: true,
        'onUpdate:modelValue': (value: boolean) => { model.value = value },
      }, { default: () => h(CategorySelector, {
        modelValue: null, categories: [{ id: 1, name: '咖啡' }, { id: 2, name: '餐饮' }],
      }) }),
    ],
  }), { attachTo: document.body })
  mounted.push(host)
  const trigger = host.get('button')
  async function open() {
    trigger.element.focus()
    await trigger.trigger('click')
    await vi.waitFor(() => expect(document.querySelector('.modal-panel.is-open')).not.toBeNull())
    return new DOMWrapper(document.querySelector<HTMLElement>('.modal-backdrop--record')!)
  }
  return { model, trigger, open }
}

describe('记账弹层', () => {
  it('先关闭分类下拉并恢复分类焦点，再关闭记账面板并恢复入口焦点', async () => {
    const { model, trigger, open } = render()
    const backdrop = await open()
    const panel = backdrop.get('.modal-panel')
    const category = panel.get('.cs-trigger')
    category.element.dispatchEvent(new MouseEvent('click', { bubbles: true }))
    await vi.waitFor(() => expect(document.activeElement).toBe(panel.get('.cs-search-input').element))
    const search = panel.get<HTMLInputElement>('.cs-search-input')
    await search.setValue('咖啡')

    await search.trigger('keydown', { key: 'Escape', isComposing: true })
    expect(panel.get('.cs-dropdown').attributes('aria-hidden')).toBe('false')
    await search.trigger('keydown', { key: 'Escape' })
    expect(model.value).toBe(true)
    expect(document.activeElement).toBe(category.element)
    expect(panel.get('.cs-dropdown').attributes('inert')).toBeDefined()
    expect(search.element.value).toBe('咖啡')

    await category.trigger('keydown', { key: 'Escape', repeat: true })
    expect(model.value).toBe(true)
    await category.trigger('keydown', { key: 'Escape' })
    expect(model.value).toBe(false)
    expect(backdrop.classes()).toContain('is-closing')
    expect(isModalScrollLocked.value).toBe(true)
    await backdrop.trigger('transitionend', { propertyName: 'opacity' })
    expect(backdrop.element.style.display).toBe('none')
    expect(isModalScrollLocked.value).toBe(false)
    expect(document.activeElement).toBe(trigger.element)
    await vi.waitFor(() => expect(window.history.state.appModal).toBeUndefined())
  })

  it('快速重开会取消旧结束事件，保留面板内容和滚动锁', async () => {
    const { model, open } = render()
    const backdrop = await open()
    const content = backdrop.get('.category-selector').element

    model.value = false
    await nextTick()
    expect(backdrop.classes()).toContain('is-closing')
    model.value = true
    await nextTick()
    await backdrop.trigger('transitionend', { propertyName: 'opacity' })
    expect(backdrop.classes()).toContain('is-open')
    expect(backdrop.get('.category-selector').element).toBe(content)
    expect(isModalScrollLocked.value).toBe(true)
    await vi.waitFor(() => expect(window.history.state.appModal).toBeTypeOf('string'))
    model.value = false
    await nextTick()
    await backdrop.trigger('transitionend', { propertyName: 'opacity' })
    await vi.waitFor(() => expect(window.history.state.appModal).toBeUndefined())
  })

  it('减少动态效果时不等待退出计时即可恢复焦点和滚动', async () => {
    reducedMotion = true
    const { model, trigger, open } = render()
    const backdrop = await open()
    expect(isModalScrollLocked.value).toBe(true)
    model.value = false
    await nextTick()
    expect(backdrop.element.style.display).toBe('none')
    expect(document.activeElement).toBe(trigger.element)
    expect(isModalScrollLocked.value).toBe(false)
    await vi.waitFor(() => expect(window.history.state.appModal).toBeUndefined())
  })
})
