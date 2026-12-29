/** What to ask the assistant, for someone who doesn't know what it can do: about the flow that is open, about all of them, and for new ones. */
const OF_THE_FLOW = [
  'What does this flow do?',
  'Why did its last run fail?',
  'Walk me through it, step by step',
  'What did its last run give?',
  'Run it, and tell me what comes out',
  'What would make it more reliable?',
  'Make it simpler, with the same results',
  'Add a chart of its results',
  'What changed between its last two versions?',
  'Run it every morning at 8',
  'When does it run next?',
]
const OF_ALL = [
  'Which flows are there, and what do they do?',
  'What failed lately, and why?',
  'What is running right now?',
  'Which flows write to a database, and to which tables?',
  'Which flows are used as steps in others?',
  'Which flows have never run?',
  'Which flows run by themselves, and when?',
  'Pause all the schedules',
  'Which connections can my flows use, and does any have a problem?',
  'Set up a connection to one of my databases, for every workspace',
  'What could I build here? Give me three ideas',
]
const NEW_ONES = [
  'Find open data on the air quality in Lyon, and make a flow that draws it',
  'Make a flow that charts how France produced its electricity yesterday',
  'Make a map of the strongest earthquakes of the week',
  'Chart the euro against the dollar over the last year',
  'Compare the weather in five cities, on a map',
  'Make a flow that lists the top stories of Hacker News',
  'Find how many people visit the museums of Paris, and chart the ten largest',
  'Find the population of the countries of Europe, and chart the largest ones',
  'Make a flow that loads a CSV file into a database, and sets the wrong rows aside',
  'Make a flow that archives a Kafka topic, with one file per day',
]

/** Three of them, never the same ones: two about what is there, and one for a new flow. */
export const someExamples = (hasFlow: boolean) => [...some(hasFlow ? OF_THE_FLOW : OF_ALL, 2), ...some(NEW_ONES, 1)]

const some = (all: string[], many: number) => all.map(one => ({ one, at: Math.random() })).sort((a, b) => a.at - b.at).slice(0, many).map(({ one }) => one)
