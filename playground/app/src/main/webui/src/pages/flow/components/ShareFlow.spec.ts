import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, expect, it, vi } from 'vitest'
import ShareFlow from '@/pages/flow/components/ShareFlow.vue'
import { writeJava } from '@/services/api/flows'

vi.mock('@/services/api/flows', () => ({ writeJava: vi.fn() }))

const share = () => mount(ShareFlow, { props: { flow: 'f', title: 'Orders of the day', text: 'steps: {}\n', workspace: 'default' }, attachTo: document.body })
const choose = async (dialog: ReturnType<typeof share>, format: string) => {
  await dialog.findAll('.switch button').find(button => button.text() === format)!.trigger('click')
  await flushPromises()
}

beforeEach(() => { vi.mocked(writeJava).mockReset() })

it('names the file of a class after it', async () => {
  vi.mocked(writeJava).mockResolvedValue({ className: 'OrdersOfTheDay', text: 'public final class OrdersOfTheDay {}\n', problems: [] })
  const dialog = share()
  expect(dialog.find('a[download]').attributes('download')).toBe('Orders-of-the-day.yml')

  await choose(dialog, 'Java')
  expect(writeJava).toHaveBeenCalledExactlyOnceWith('default', 'f', 'Orders of the day', 'steps: {}\n')
  expect(dialog.find('a[download]').attributes('download')).toBe('OrdersOfTheDay.java')
  expect(dialog.find('.cm-content').text()).toContain('public final class OrdersOfTheDay {}')

  await choose(dialog, 'JSON')
  await choose(dialog, 'Java')
  expect(writeJava).toHaveBeenCalledOnce()
  dialog.unmount()
})

it("tells what can't be written", async () => {
  vi.mocked(writeJava).mockResolvedValue({ className: null, text: null, problems: [{ step: 'report', setting: null, message: "names an input in when, which can't be written in Java yet" }] })
  const dialog = share()
  await choose(dialog, 'Java')
  expect(dialog.find('[role=alert] li').text()).toBe("report  names an input in when, which can't be written in Java yet")
  expect(dialog.find('a[download]').exists()).toBe(false)

  vi.mocked(writeJava).mockImplementation(async () => { throw new Error('The server is away') })
  const other = share()
  await choose(other, 'Java')
  expect(other.find('[role=alert]').text()).toBe('The server is away')
  dialog.unmount()
  other.unmount()
})
