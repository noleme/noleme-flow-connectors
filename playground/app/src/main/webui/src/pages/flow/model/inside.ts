import type { Inside, Place, Step } from '@/domain/flow'
import type { FrameSet } from '@/pages/flow/model/around'
import { arrange, type Size } from '@/pages/flow/model/layout'

/** A node of a slice, or one of the ports of the step. */
export interface InnerView extends Place, Size {
  id: string
  label: string
  /** None for a port. */
  kind: string | null
  title: string
  /** For a step of a flow, which can be changed for this use of it: as it is there, and what the graph tells of it here. */
  step?: Step
  here?: { isChanged: boolean; around: FrameSet[]; problems: string[] }
}

export interface InsideView extends Size {
  nodes: InnerView[]
  /** The paths of the lines between them. */
  lines: string[]
  /** Those from the inputs that a step has in its settings. */
  settings: string[]
}

const NODE = { width: 148, height: 34 }, PORT_HEIGHT = 20, LETTER = 6.5, SETTINGS_TOP = 27, GAPS = { x: 26, y: 8 }

/** What a slice is made of, as a small graph between its ports. */
export function insideOf({ inputs, nodes, outputs }: Inside): InsideView {
  const port = (id: string, name: string) => ({ id, label: name, kind: null, title: `The port ${name}`, width: 16 + LETTER * name.length, height: PORT_HEIGHT })
  const all = [
    ...Object.entries(inputs).map(([name, id]) => ({ ...port(id, name), from: [] as string[], settings: [] as string[] })),
    ...nodes.map(node => ({
      ...NODE, id: node.id, label: node.label ?? node.kind, kind: node.kind, from: node.from, settings: node.settings, ...(node.step ? { step: node.step } : {}),
      title: [node.label, node.kind, node.slices.length && `in ${node.slices.join(', ')}`, node.at].filter(Boolean).join('\n'),
    })),
    ...Object.entries(outputs).map(([name, id]) => ({ ...port(`out ${name}`, name), from: [id], settings: [] as string[] })),
  ]
  const byId = new Map(all.map(one => [one.id, one]))
  const ties = all.flatMap(({ id, from, settings, height }) => [...from.map(other => ({ other, into: height / 2 })), ...settings.map(other => ({ other, into: SETTINGS_TOP }))]
    .flatMap(({ other, into }) => byId.has(other) ? { from: other, to: id, out: byId.get(other)!.height / 2, into } : []))
  const places = arrange(all.map(one => one.id), ties, id => ({ ...byId.get(id)!, first: byId.get(id)!.height / 2 }), GAPS)
  const views = all.map(({ from: _, settings: _settings, ...one }) => ({ ...one, ...places.get(one.id)! }))
  const placed = new Map(views.map(one => [one.id, one]))
  const line = (from: string, to: string, height: number) => {
    const a = placed.get(from), b = placed.get(to)!
    if (!a)
      return []
    const [x1, y1, x2, y2] = [a.x + a.width, a.y + a.height / 2, b.x, b.y + height], half = (x1 + x2) / 2
    return [`M${x1} ${y1}C${half} ${y1} ${half} ${y2} ${x2} ${y2}`]
  }
  return {
    width: Math.max(0, ...views.map(one => one.x + one.width)),
    height: Math.max(0, ...views.map(one => one.y + one.height)),
    nodes: views,
    lines: all.flatMap(({ id, from, height }) => from.flatMap(other => line(other, id, height / 2))),
    settings: all.flatMap(({ id, settings }) => settings.flatMap(other => line(other, id, SETTINGS_TOP))),
  }
}
