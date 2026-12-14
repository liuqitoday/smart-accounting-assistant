import { enableAutoUnmount, flushPromises, mount, VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, KeepAlive, reactive, ref } from 'vue'
import { ApiError } from '@/api/http'
import { transactionsApi } from '@/api'
import ResultCard from '@/components/analysis/ResultCard.vue'
import type { AnalysisMessage, PageResponse, Transaction } from '@/types'

const chat = vi.fn()
const messages = vi.fn()
const list = vi.fn()
const routerPush = vi.fn()
const routeState = reactive({ query: {} as Record<string, string | string[] | undefined> })

vi.mock('@/api', () => ({
  analysisApi: {
    chat: (...args: unknown[]) => chat(...args),
    messages: (...args: unknown[]) => messages(...args),
    clearMessages: vi.fn(),
  },
  transactionsApi: {
    capabilities: vi.fn().mockResolvedValue({ textParsingEnabled: true }),
    list: (...args: unknown[]) => list(...args),
    get: vi.fn(),
    update: vi.fn(),
    delete: vi.fn(),
    restore: vi.fn(),
    updateTags: vi.fn(),
    export: vi.fn(),
    import: vi.fn(),
  },
  accountsApi: { list: vi.fn().mockResolvedValue([]), options: vi.fn().mockResolvedValue([]) },
  categoriesApi: { list: vi.fn().mockResolvedValue([]) },
  tagsApi: { list: vi.fn().mockResolvedValue([]) },
}))

vi.mock('vue-router', () => ({
  useRouter: () => ({ push: routerPush }),
  useRoute: () => routeState,
}))

window.scrollTo = vi.fn()
if (!window.matchMedia) {
  window.matchMedia = vi.fn().mockReturnValue({
    matches: false,
    media: '',
    addEventListener: vi.fn(),
    removeEventListener: vi.fn(),
    addListener: vi.fn(),
    removeListener: vi.fn(),
    dispatchEvent: vi.fn(),
    onchange: null,
  }) as unknown as typeof window.matchMedia
}

vi.mock('chart.js', () => {
  class Chart {
    static register(): void {}
    destroy(): void {}
  }
  return {
    Chart,
    ArcElement: {},
    CategoryScale: {},
    DoughnutController: {},
    Legend: {},
    LinearScale: {},
    LineController: {},
    LineElement: {},
    PointElement: {},
    Tooltip: {},
  }
})

import AnalysisView from './AnalysisView.vue'
import TransactionsView from './TransactionsView.vue'

function userMessage(content: string): AnalysisMessage {
  return { id: 1, role: 'USER', content, payload: null, status: 'OK', createdAt: '2026-08-25T12:00:00' }
}

function assistantMessageWithFollowUps(questions: string[]): AnalysisMessage {
  return {
    id: 2,
    role: 'ASSISTANT',
    content: '已完成分析',
    payload: JSON.stringify({
      schemaVersion: 2,
      rawPlan: {},
      normalizedPlan: {},
      results: [],
      status: 'OK',
      warnings: [],
      followUps: questions.map(question => ({ label: question, question })),
    }),
    status: 'OK',
    createdAt: '2026-08-25T12:00:01',
  }
}

function emptyPage(): PageResponse<Transaction> {
  return {
    content: [],
    totalElements: 0,
    totalPages: 0,
    size: 20,
    number: 0,
    first: true,
    last: true,
  }
}

function emptyMessages(): PageResponse<AnalysisMessage> {
  return {
    content: [],
    totalElements: 0,
    totalPages: 0,
    size: 20,
    number: 0,
    first: true,
    last: true,
  }
}

function mockPageScroll(top: number, clientHeight: number, scrollHeight: () => number): { top: number } {
  const position = { top }
  const scroller = document.scrollingElement ?? document.documentElement
  vi.spyOn(scroller, 'scrollTop', 'get').mockImplementation(() => position.top)
  vi.spyOn(scroller, 'clientHeight', 'get').mockReturnValue(clientHeight)
  vi.spyOn(scroller, 'scrollHeight', 'get').mockImplementation(scrollHeight)
  vi.mocked(window.scrollTo).mockImplementation((options?: ScrollToOptions) => { position.top = options?.top ?? position.top })
  return position
}

enableAutoUnmount(afterEach)

describe('AnalysisView', () => {
  beforeEach(() => {
    localStorage.clear()
    chat.mockReset()
    messages.mockReset()
    list.mockReset()
    routerPush.mockReset()
    vi.mocked(window.scrollTo).mockReset()
    routeState.query = {}
    messages.mockResolvedValue(emptyMessages())
    list.mockResolvedValue(emptyPage())
  })

  afterEach(() => {
    vi.restoreAllMocks()
    vi.unstubAllGlobals()
    vi.useRealTimers()
  })

  async function mountAnalysis(): Promise<VueWrapper> {
    const wrapper = mount(AnalysisView, {
      global: {
        stubs: {
          RouterLink: { template: '<a><slot /></a>' },
          AppShell: { template: '<div><slot /></div>' },
          PageHeader: { template: '<div><slot name="actions" /></div>' },
          MessageBanner: { template: '<div />' },
          UiModal: { template: '<div />' },
        },
      },
    })
    await flushPromises()
    return wrapper
  }


  it('does not submit an Enter used to confirm Chinese input', async () => {
    chat.mockResolvedValue({ userMessage: userMessage('午餐支出'), assistantMessage: assistantMessageWithFollowUps([]) })
    const wrapper = await mountAnalysis()
    const input = wrapper.find('textarea')
    await input.setValue('午餐支出')
    await input.trigger('compositionstart')
    await input.trigger('keydown', { key: 'Enter', isComposing: true })
    expect(chat).not.toHaveBeenCalled()
    await input.trigger('compositionend')
    await input.trigger('keydown', { key: 'Enter', keyCode: 229 })
    expect(chat).not.toHaveBeenCalled()
    await input.trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(chat).toHaveBeenCalledTimes(1)
  })

  it('restores an unsent draft after the view is mounted again', async () => {
    const first = await mountAnalysis()
    await first.find('textarea').setValue('等会儿查询本月餐饮')
    first.unmount()
    const restored = await mountAnalysis()
    expect((restored.find('textarea').element as HTMLTextAreaElement).value).toBe('等会儿查询本月餐饮')
  })

  it('retains an in-flight response across tab switches without scrolling the other view', async () => {
    let resolveChat!: (value: unknown) => void
    chat.mockReturnValueOnce(new Promise(resolve => { resolveChat = resolve }))
    const visible = ref(true)
    const Other = defineComponent({ render: () => h('div', '其他页面') })
    const Host = defineComponent({ render: () => h(KeepAlive, null, { default: () => visible.value ? h(AnalysisView) : h(Other) }) })
    const wrapper = mount(Host, { global: { stubs: {
      PageHeader: { template: '<div><slot name="actions" /></div>' },
      MessageBanner: { template: '<div />' }, UiModal: { template: '<div />' }
    } } })
    await flushPromises()
    await wrapper.find('textarea').setValue('后台继续分析')
    await wrapper.find('button.send').trigger('click')
    visible.value = false
    await flushPromises()
    const scrollCalls = vi.mocked(window.scrollTo).mock.calls.length
    resolveChat({ userMessage: userMessage('后台继续分析'), assistantMessage: assistantMessageWithFollowUps(['已返回结果']) })
    await flushPromises()
    expect(vi.mocked(window.scrollTo).mock.calls.length).toBe(scrollCalls)
    expect(wrapper.text()).toContain('其他页面')
    visible.value = true
    await flushPromises()
    expect(wrapper.text()).toContain('已返回结果')
    expect(wrapper.find('.reply-arrival').exists()).toBe(false)
    expect(chat).toHaveBeenCalledTimes(1)
    expect(messages).toHaveBeenCalledTimes(1)
  })

  it('未配置 AI 时可查看历史，不展示不可用的提问框', async () => {
    vi.mocked(transactionsApi.capabilities).mockResolvedValueOnce({ textParsingEnabled: false, imageParsingEnabled: false, maxImageSizeBytes: 0, supportedImageTypes: [], maxTransactionsPerImage: 0 })
    messages.mockResolvedValueOnce({ ...emptyMessages(), content: [userMessage('历史提问')] })
    const wrapper = await mountAnalysis()
    expect(wrapper.text()).toContain('历史提问')
    expect(wrapper.text()).toContain('查看统计')
    expect(wrapper.find('.question-input').exists()).toBe(false)
  })

  it('optimistically shows the question and exposes server follow-ups', async () => {
    chat.mockResolvedValue({
      userMessage: userMessage('本月支出'),
      assistantMessage: assistantMessageWithFollowUps(['查看明细']),
    })
    const wrapper = await mountAnalysis()
    await wrapper.find('textarea').setValue('本月支出')
    await wrapper.find('button.send').trigger('click')
    expect(wrapper.text()).toContain('本月支出')
    await flushPromises()
    expect(wrapper.text()).toContain('查看明细')
  })

  it('only fades the live successful reply, then clears the one-shot animation', async () => {
    messages.mockResolvedValueOnce({ ...emptyMessages(), content: [{ ...assistantMessageWithFollowUps([]), id: 20 }] })
    let resolveChat!: (value: unknown) => void
    chat.mockReturnValueOnce(new Promise(resolve => { resolveChat = resolve }))
    const wrapper = await mountAnalysis()

    expect(wrapper.get('[data-message-id="20"]').classes()).not.toContain('reply-arrival')
    await wrapper.vm.askQuestion('本月支出')
    expect(wrapper.find('.loading-placeholder').exists()).toBe(true)
    expect(wrapper.find('.reply-arrival').exists()).toBe(false)
    resolveChat({ userMessage: userMessage('本月支出'), assistantMessage: assistantMessageWithFollowUps([]) })
    await flushPromises()

    const reply = wrapper.get('.reply-arrival')
    expect(reply.attributes('data-message-id')).toBe('2')
    expect(wrapper.findAll('.reply-arrival')).toHaveLength(1)
    await reply.trigger('animationend')
    expect(wrapper.find('.reply-arrival').exists()).toBe(false)
    expect(reply.text()).toContain('已完成分析')
  })

  it('shows the live reply without animation when motion is reduced', async () => {
    const preference = window.matchMedia('(prefers-reduced-motion: reduce)')
    vi.stubGlobal('matchMedia', vi.fn().mockReturnValue({ ...preference, matches: true }))
    chat.mockResolvedValueOnce({ userMessage: userMessage('本月支出'), assistantMessage: assistantMessageWithFollowUps([]) })
    const wrapper = await mountAnalysis()

    await wrapper.vm.askQuestion('本月支出')
    await flushPromises()
    expect(wrapper.get('[data-message-id="2"]').text()).toContain('已完成分析')
    expect(wrapper.find('.reply-arrival').exists()).toBe(false)
  })

  it('follows the new question and a taller reply when already near the bottom', async () => {
    let resolveChat!: (value: unknown) => void
    chat.mockReturnValueOnce(new Promise(resolve => { resolveChat = resolve }))
    const wrapper = await mountAnalysis()
    mockPageScroll(875, 600, () => {
      if (wrapper.find('[data-message-id="2"]').exists()) return 2300
      return wrapper.find('.loading-placeholder').exists() ? 1620 : 1500
    })

    await wrapper.vm.askQuestion('本月支出')
    await flushPromises()
    expect(window.scrollTo).toHaveBeenLastCalledWith({ top: 1020, behavior: 'instant' })
    resolveChat({ userMessage: userMessage('本月支出'), assistantMessage: assistantMessageWithFollowUps([]) })
    await flushPromises()
    expect(window.scrollTo).toHaveBeenLastCalledWith({ top: 1700, behavior: 'instant' })
  })

  it('still follows a near-instant reply after the pending content is rendered', async () => {
    chat.mockResolvedValueOnce({ userMessage: userMessage('本月支出'), assistantMessage: assistantMessageWithFollowUps([]) })
    const wrapper = await mountAnalysis()
    mockPageScroll(875, 600, () => {
      if (wrapper.find('[data-message-id="2"]').exists()) return 2300
      return wrapper.find('.loading-placeholder').exists() ? 1620 : 1500
    })

    await wrapper.vm.askQuestion('本月支出')
    await flushPromises()
    expect(window.scrollTo).toHaveBeenLastCalledWith({ top: 1700, behavior: 'instant' })
  })

  it('does not move the viewport after the reader scrolls up while waiting', async () => {
    let resolveChat!: (value: unknown) => void
    chat.mockReturnValueOnce(new Promise(resolve => { resolveChat = resolve }))
    const wrapper = await mountAnalysis()
    const position = mockPageScroll(900, 600, () => wrapper.find('[data-message-id="2"]').exists() ? 2300 : 1500)
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    await wrapper.vm.askQuestion('本月支出')
    await flushPromises()
    position.top = 350
    vi.advanceTimersByTime(8000)
    await flushPromises()
    expect(wrapper.get('.loading-placeholder').text()).toContain('分析仍在继续')
    resolveChat({ userMessage: userMessage('本月支出'), assistantMessage: assistantMessageWithFollowUps([]) })
    await flushPromises()

    expect(wrapper.get('[data-message-id="2"]').text()).toContain('已完成分析')
    expect(window.scrollTo).not.toHaveBeenCalled()
    expect(position.top).toBe(350)
  })

  it('does not force-follow on send from history but follows when the reader returns to the bottom', async () => {
    let resolveChat!: (value: unknown) => void
    chat.mockReturnValueOnce(new Promise(resolve => { resolveChat = resolve }))
    const wrapper = await mountAnalysis()
    const position = mockPageScroll(350, 600, () => wrapper.find('[data-message-id="2"]').exists() ? 2300 : 1500)
    await wrapper.vm.askQuestion('本月支出')
    expect(window.scrollTo).not.toHaveBeenCalled()

    position.top = 870
    resolveChat({ userMessage: userMessage('本月支出'), assistantMessage: assistantMessageWithFollowUps([]) })
    await flushPromises()
    expect(window.scrollTo).toHaveBeenLastCalledWith({ top: 1700, behavior: 'instant' })
  })

  it('preserves the position at the time older history is prepended, not the time of the request', async () => {
    messages.mockResolvedValueOnce({ ...emptyMessages(), content: [userMessage('最近的对话')], last: false })
    let resolveOlder!: (value: unknown) => void
    messages.mockReturnValueOnce(new Promise(resolve => { resolveOlder = resolve }))
    const wrapper = await mountAnalysis()
    let anchorTop = 260
    vi.spyOn(wrapper.get('[data-message-id="1"]').element, 'getBoundingClientRect').mockImplementation(() => {
      const prependedHeight = wrapper.find('[data-message-id="21"]').exists() ? 180 : 0
      return new DOMRect(0, anchorTop + prependedHeight, 140, 40)
    })

    await wrapper.get('.load-more').trigger('click')
    anchorTop = 120
    resolveOlder({ ...emptyMessages(), content: [{ ...assistantMessageWithFollowUps([]), id: 21 }] })
    await flushPromises()
    expect(window.scrollTo).toHaveBeenLastCalledWith({ top: 180, behavior: 'instant' })
    expect(wrapper.find('.reply-arrival').exists()).toBe(false)
  })

  it('classifies rate-limit, plan, query and network failures with retry', async () => {
    chat.mockRejectedValueOnce(new ApiError('今日提问次数已达上限', 400, {
      success: false,
      message: '今日提问次数已达上限',
      data: null,
      errorCode: 'RATE_LIMITED',
    }))
    const wrapper = await mountAnalysis()
    await wrapper.vm.askQuestion('本月支出')
    await flushPromises()
    expect(wrapper.text()).toContain('达到分析次数上限')
    expect(wrapper.find('button.retry-button').exists()).toBe(true)
    expect(wrapper.find('.reply-arrival').exists()).toBe(false)
  })

  it('clicking transaction result navigates with period/type/category filters', async () => {
    chat.mockResolvedValue({
      userMessage: userMessage('本月支出'),
      assistantMessage: {
        id: 2,
        role: 'ASSISTANT',
        content: '已完成分析',
        payload: JSON.stringify({
          schemaVersion: 2,
          rawPlan: {},
          normalizedPlan: {},
          results: [{
            kind: 'TRANSACTIONS',
            title: '明细',
            metric: 'SUM',
            unit: 'CNY',
            transactionType: 'EXPENSE',
            period: { current: { start: '2026-08-01', end: '2026-08-25' } },
            filters: { categoryId: 3 },
            warnings: [],
            values: { totalCount: 1, displayedCount: 1, detailsOmitted: false },
            transactions: [{
              id: 9,
              amount: '12.00',
              type: 'EXPENSE',
              date: '2026-08-10',
              description: '咖啡',
              category: '餐饮',
              parentCategory: null,
              account: null,
              merchant: '咖啡',
            }],
          }],
          status: 'OK',
          warnings: [],
          followUps: [],
        }),
        status: 'OK',
        createdAt: '2026-08-25T12:00:01',
      },
    })
    const wrapper = await mountAnalysis()
    await wrapper.vm.askQuestion('本月支出')
    await flushPromises()
    await wrapper.findComponent(ResultCard).vm.$emit('open-transactions', {
      startDate: '2026-08-01',
      endDate: '2026-08-25',
      type: 'EXPENSE',
      categoryId: 3,
    })
    expect(routerPush).toHaveBeenCalledWith({
      name: 'transactions',
      query: {
        startDate: '2026-08-01',
        endDate: '2026-08-25',
        type: 'EXPENSE',
        categoryId: '3',
      },
    })
  })

  it('hydrates transaction filters from route query once and preserves back navigation', async () => {
    routeState.query = { startDate: '2026-08-01', endDate: '2026-08-25', type: 'EXPENSE' }
    mount(TransactionsView, {
      global: {
        stubs: {
          AppShell: { template: '<div><slot /></div>' },
          PageHeader: { template: '<div><slot name="actions" /></div>' },
          MessageBanner: { template: '<div />' },
          UiModal: { template: '<div />' },
          CategorySelector: { template: '<div />' },
          TagSelector: { template: '<div />' },
          TransactionFlow: { template: '<div />' },
          RecurringBillsModal: { template: '<div />' },
        },
      },
    })
    await flushPromises()
    expect(list).toHaveBeenCalledWith(expect.objectContaining({
      startDate: '2026-08-01',
      endDate: '2026-08-25',
      type: 'EXPENSE',
    }))
  })

  it('keeps an in-flight question when history arrives late and then merges it', async () => {
    let resolveHistory: ((value: unknown) => void) | undefined
    messages.mockReset()
    messages.mockImplementationOnce(() => new Promise(resolve => { resolveHistory = resolve }))
    let resolveChat: ((value: unknown) => void) | undefined
    chat.mockImplementationOnce(() => new Promise(resolve => { resolveChat = resolve }))

    const wrapper = mount(AnalysisView, {
      global: {
        stubs: {
          AppShell: { template: '<div><slot /></div>' },
          PageHeader: { template: '<div><slot name="actions" /></div>' },
          MessageBanner: { template: '<div />' },
          UiModal: { template: '<div />' },
        },
      },
    })
    await wrapper.vm.askQuestion('进行中的问题')
    expect(wrapper.text()).toContain('进行中的问题')

    resolveHistory?.({
      content: [{
        id: 5,
        role: 'USER',
        content: '更早的问题',
        payload: null,
        status: 'OK',
        createdAt: '2026-08-24T12:00:00',
      }],
      totalElements: 1,
      totalPages: 1,
      size: 20,
      number: 0,
      first: true,
      last: true,
    })
    await flushPromises()
    expect(wrapper.text()).toContain('进行中的问题')
    expect(wrapper.text()).toContain('更早的问题')

    resolveChat?.({
      userMessage: {
        id: 6,
        role: 'USER',
        content: '进行中的问题',
        payload: null,
        status: 'OK',
        createdAt: '2026-08-25T12:00:00',
      },
      assistantMessage: assistantMessageWithFollowUps([]),
    })
    await flushPromises()
    expect(wrapper.text()).toContain('进行中的问题')
    expect(wrapper.text()).toContain('更早的问题')
  })

  it('ignores follow-up clicks while a question is in flight', async () => {
    let resolveChat: ((value: unknown) => void) | undefined
    chat.mockImplementationOnce(() => new Promise(resolve => { resolveChat = resolve }))
    const wrapper = await mountAnalysis()
    await wrapper.vm.askQuestion('本月支出')
    await wrapper.vm.askQuestion('查看明细')
    expect(chat).toHaveBeenCalledTimes(1)
    resolveChat?.({
      userMessage: userMessage('本月支出'),
      assistantMessage: assistantMessageWithFollowUps(['查看明细']),
    })
    await flushPromises()
  })
})
