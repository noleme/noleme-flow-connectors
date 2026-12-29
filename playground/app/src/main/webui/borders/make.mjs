/*
 * Makes the borders of the maps from Natural Earth, which is in the public domain. Only run it to change them:
 *
 *   node borders/make.mjs
 *
 * The page has the shapes, and the server the codes and the names, to find which area a row is about.
 */
import { writeFile } from 'node:fs/promises'

const SOURCE = 'https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson'

const given = values => [...new Set(values.filter(value => value && value !== '-99'))]
const maps = [
  {
    file: 'countries', source: 'ne_50m_admin_0_countries', grid: 0.02, isIn: () => true,
    /* ISO_A2 has nothing for France and for Norway */
    areaOf: of => ({ code: of.ISO_A2_EH === '-99' ? of.ADM0_A3 : of.ISO_A2_EH, name: of.NAME_EN ?? of.NAME, also: given([of.ISO_A3_EH, of.ADM0_A3, of.NAME, of.NAME_LONG, of.ADMIN, of.FORMAL_EN]) }),
  },
  {
    file: 'french-departments', source: 'ne_10m_admin_1_states_provinces', grid: 0.002, isIn: of => of.iso_3166_2?.startsWith('FR-') && of.adm0_a3 === 'FRA',
    areaOf: of => {
      const code = { GP: '971', MQ: '972', GF: '973', RE: '974', YT: '976' }[of.iso_3166_2.slice(3)] ?? of.iso_3166_2.slice(3)
      /* A file of numbers has 1 rather than 01. Two of the English names are misspelt */
      return { code, name: of.name_fr, also: given([of.iso_3166_2, code.replace(/^0/, '')]) }
    },
  },
]

/** Neighbours have the same points along their border. They are on a grid, so both still have after that, and it's a third of the size. */
function ringOf(points, grid) {
  const ring = points.map(place => place.slice(0, 2).map(degrees => Math.round(degrees / grid))).filter((at, index, all) => !index || at[0] !== all[index - 1][0] || at[1] !== all[index - 1][1])
  return ring.length < 4 ? null : ring
}

const extentOf = ring => {
  const [across, up] = [0, 1].map(axis => ring.map(at => at[axis]))
  return (Math.max(...across) - Math.min(...across)) * (Math.max(...up) - Math.min(...up))
}

/** The largest first. The points of a ring are steps from the one before. */
function shapeOf({ type, coordinates }, grid) {
  const shapes = (type === 'Polygon' ? [coordinates] : coordinates).map(rings => rings.map(ring => ringOf(ring, grid)).filter(Boolean)).filter(rings => rings.length)
  if (!shapes.length) {
    /* Smaller than the grid, such as the Vatican */
    const [x, y] = (type === 'Polygon' ? coordinates : coordinates[0])[0][0].map(degrees => Math.round(degrees / grid))
    shapes.push([[[x, y], [x + 1, y], [x + 1, y + 1], [x, y + 1], [x, y]]])
  }
  return shapes.toSorted(([one], [other]) => extentOf(other) - extentOf(one))
}
const packed = ring => ring.flatMap(([x, y], index) => index ? [x - ring[index - 1][0], y - ring[index - 1][1]] : [x, y])

for (const { file, source, grid, isIn, areaOf } of maps) {
  const { features } = await (await fetch(`${SOURCE}/${source}.geojson`)).json()
  const areas = new Map()
  for (const { properties, geometry } of features.filter(({ properties }) => isIn(properties))) {
    const area = { ...areaOf(properties), shape: shapeOf(geometry, grid) }
    const same = areas.get(area.code)
    /* Some islands are apart from the country whose code they have */
    const [main, other] = !same || extentOf(area.shape[0][0]) > extentOf(same.shape[0][0]) ? [area, same] : [same, area]
    areas.set(area.code, { ...main, shape: [...main.shape, ...other?.shape ?? []] })
  }
  const all = [...areas.values()].toSorted((one, other) => one.code < other.code ? -1 : 1)
  await writeFile(new URL(`../src/assets/borders/${file}.json`, import.meta.url), JSON.stringify({ grid, areas: all.map(({ code, name, shape }) => ({ code, name, shape: shape.map(rings => rings.map(packed)) })) }))
  await writeFile(new URL(`../../resources/borders/${file}.json`, import.meta.url), `[\n${all.map(({ code, name, also }) => `  ${JSON.stringify({ code, name, also: also.filter(one => one !== code && one !== name) })}`).join(',\n')}\n]\n`)
  console.log(file, all.length, 'areas')
}
