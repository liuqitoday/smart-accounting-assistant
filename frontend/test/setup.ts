// Recent Node versions expose their own Web Storage globals. Test environments
// can retain those instead of jsdom's per-document storage, and Node 26
// returns undefined unless --localstorage-file is set. Browser tests must use
// the actual jsdom storage so data stays isolated in each test environment.
const browser = (globalThis as typeof globalThis & {
  jsdom: { window: Window }
}).jsdom.window

for (const key of ['localStorage', 'sessionStorage'] as const) {
  Object.defineProperty(globalThis, key, {
    configurable: true,
    get: () => browser[key],
  })
}
