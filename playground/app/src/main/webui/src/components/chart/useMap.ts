import * as Leaflet from 'leaflet'
import 'leaflet/dist/leaflet.css'
import { onBeforeUnmount, onMounted, type ShallowRef } from 'vue'
import type { Position } from '@/components/chart/maps'
import { getBackground } from '@/services/api/map'

interface Shown {
  /** What is in view at first. */
  reach: () => Position[]
  /** Everything, in place of what was there. */
  draw: (map: Leaflet.Map) => void
  /** Someone looks elsewhere, or closer. */
  move: (map: Leaflet.Map) => void
}

/** A map in a frame, on its background. */
export function useMap(frame: Readonly<ShallowRef<HTMLElement | null>>, { reach, draw, move }: Shown) {
  let map: Leaflet.Map | undefined
  const size = new ResizeObserver(() => map?.invalidateSize())

  onMounted(async () => {
    const made = map = Leaflet.map(frame.value!, { maxZoom: 19, zoomSnap: 0.5, worldCopyJump: true })
    map.attributionControl.setPrefix(false)
    /* Leaflet gives it the focus when it's clicked, which would move the page under the pointer */
    frame.value!.focus = () => HTMLElement.prototype.focus.call(frame.value, { preventScroll: true })
    map.on('moveend', () => move(made))
    size.observe(frame.value!)
    look()
    const background = await getBackground().catch(() => null)
    if (background?.tiles && map)
      Leaflet.tileLayer(background.tiles, { maxZoom: 19, attribution: background.credit ?? undefined }).addTo(map)
  })
  onBeforeUnmount(() => {
    size.disconnect()
    map?.remove()
    map = undefined
  })

  /** All of it is in view, as at first. */
  function look() {
    if (!map)
      return
    const all = reach()
    if (all.length)
      map.fitBounds(Leaflet.latLngBounds(all), { padding: [30, 30], maxZoom: 14, animate: false })
    else
      map.setView([20, 0], 1.5)
    draw(map)
  }

  return { look, again: () => { if (map) draw(map) } }
}

/** A click keeps it open, for its links: it isn't there twice then. */
export const told = <T extends Leaflet.Layer>(layer: T, write: () => HTMLElement, options?: Leaflet.TooltipOptions): T => layer
  .on('popupopen tooltipopen', () => { if (layer.isPopupOpen()) layer.closeTooltip() })
  .bindTooltip(write, { className: 'chart-tip', opacity: 1, offset: [8, 0], ...options })
  .bindPopup(write, { className: 'chart-popup' })
  .on('tooltipopen mousemove', () => keepInside(layer.getTooltip()?.getElement())) as T

/** Leaflet chooses the side that has room, but not the height: what is past the edge of the map would be hidden. */
function keepInside(tip: HTMLElement | undefined) {
  const frame = tip?.closest('.chart-map')?.getBoundingClientRect()
  if (!tip || !frame)
    return
  tip.style.marginTop = '0'
  const { top, bottom } = tip.getBoundingClientRect()
  tip.style.marginTop = `${Math.max(frame.top + 8 - top, Math.min(0, frame.bottom - 8 - bottom))}px`
}

/**
 * A name goes to the right of its place, or else to the left. If it would hide a place or another name there too, it waits for a closer look.
 * @param others what else can't be hidden
 */
export function makeRoom(shown: HTMLElement[], others: DOMRect[] = []) {
  const taken = [...shown.map(pin => pin.querySelector('.place-pin')!.getBoundingClientRect()), ...others]
  shown.forEach((pin, index) => {
    const name = pin.querySelector('.place-name')!
    const isFree = (side: string) => {
      name.className = `place-name ${side}`
      const box = name.getBoundingClientRect()
      const isFree = taken.every((other, at) => at === index || box.left >= other.right || box.right <= other.left || box.top >= other.bottom || box.bottom <= other.top)
      if (isFree)
        taken.push(box)
      return isFree
    }
    if (!isFree('') && !isFree('is-left'))
      name.classList.add('is-waiting')
  })
}

/** A place in the page rather than on the canvas, with its name. */
export function pinOf(at: Position, size: number, name: string | null, options?: Leaflet.MarkerOptions): { pin: HTMLElement; marker: Leaflet.Marker } {
  const pin = document.createElement('span')
  pin.className = 'place-pin'
  pin.style.setProperty('--place-size', `${size}px`)
  if (name !== null) {
    const label = document.createElement('span')
    label.className = 'place-name'
    label.textContent = name
    pin.append(label)
  }
  return { pin, marker: Leaflet.marker(at, { icon: Leaflet.divIcon({ html: pin, className: 'place', iconSize: [size, size] }), ...options }) }
}
