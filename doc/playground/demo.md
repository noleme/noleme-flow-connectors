# The Demo Shop

The samples of [the playground](../14-playground.md) work for a small tool shop that doesn't exist. Its page, at <http://localhost:8190/demo/>, leads to each of its flows, and shows what they did: the orders, the messages, the files and the prices.

![The page of the demo shop, with its latest orders, files and messages, and its catalog](../images/playground/demo.webp)

It comes with the setting `playground.demo` and needs nothing else. The database and the files of the shop are in the memory of the playground, and start afresh each time that it does.

## A First Tour

Keep the page of the shop open next to the playground. It updates by itself.

1. Choose *Refresh the prices*, and run the flow that opens. The catalog now has 15 more products, and shows the former price of the first ten.
2. Run *Take an order*, with the SKU of one of these products. The order is on the page, and the team hears about it in the chat.
3. Run *Report the sales*. Its chart is in the results of the run, and its CSV file is on the page.

These flows are in the workspace *Demo*:

| Flow | What it does | What it shows |
|---|---|---|
| `take-order` | saves an order, and tells the chat | [a flow that a program calls](#taking-orders) |
| `live-orders` | saves the orders of the website as they come | [a flow that never ends](#following-the-orders-live) |
| `load-orders` | loads the orders of a day from three compressed files, and sets aside the wrong ones | files that are read together, and a load that is safe to repeat |
| `refresh-prices` | updates the products from the API of a partner | an API that answers page by page |
| `sales-report` | totals what each customer ordered | a chart, and a file |
| `night-run` | refreshes the prices, loads the orders of a day, then reports the sales | flows that are the steps of another |

## Following the Orders Live

Customers order on the website of the shop about once per second. `live-orders` reads these orders from an HTTP answer that never ends. It saves each one at once, charts what sold in the last 10 seconds, and writes a file each minute.

The website sends an order twice now and then, as many do when they aren't sure that it arrived. The database refuses the second one, which goes to the result `refused orders`: [it doesn't stop the flow](../13-flow-files.md#when-a-step-fails).

![The flow live-orders while it runs, with the chart of the last 10 seconds](../images/playground/demo-flow.webp)

Run it to watch it work, or [set its schedule to *Always active*](schedules-and-apis.md#schedules) to leave it on. The website doesn't keep the orders that come while the flow is stopped: they are lost. If you can't afford that with yours, have it send them to a broker such as [Kafka](connections.md).

## Taking Orders

`take-order` answers a program instead of a person. It looks up the price of a product, saves the order, tells the chat, and answers with the order.

[Turn on its API](schedules-and-apis.md#calling-a-flow-from-a-program), and let it take the three inputs. Then order two hammers, with the address that the window gives:

```
curl http://localhost:8190/api/flows/run/2ef6456c-1932-4149-9917-67ab6e8a214a \
  -H "Content-Type: application/json" \
  -d '{ "customer": "ada", "sku": "SKU-100", "quantity": 2 }'
```

The chat says "ada ordered 2 x Hammer". If the chat doesn't answer, the order is still taken: [that step may fail](../13-flow-files.md#when-a-step-fails).

## What Is Behind It

The workspace *Demo* has two connections, `shop` and `store`. [The blueprints](flows.md#blueprints) look for these names too: most of them run in this workspace as they are.

| | What it is | Which flows use it |
|---|---|---|
| The database | the connection `shop`: an SQLite database in memory, apart from the one of the playground. It keeps the last 1,000 orders | all the flows of the shop |
| The files | the connection `store`: a small S3-compatible store in memory, at `/demo/store`. It keeps the last 200 files that flows write, of 1 MB at most and 20 MB in all | `load-orders`, `sales-report`, `live-orders` |
| The website | an order per second, some of them twice, at `/demo/orders/live` | `live-orders` |
| The chat | takes `{"text": "..."}` at `/demo/chat/CHANNEL`, as the webhooks of many chats do. It keeps the last 100 messages | `take-order`, *Tell a channel* |
| The partner's API | products in pages of ten, at `/partner/products`. It takes prices with `PUT`, at `/partner/listings/SKU` | `refresh-prices`, *An API into a database*, *A database into an API* |
| The partner's API on a bad day | refuses the first call for each product, at `/partner/busy/products/SKU` | *Rows enriched by an API* |
| The partner's website | pages to crawl, at `/partner/shop/` | *A site into a table* |

> 🚨 The demo has no login, even when the playground has one: anyone who can reach it can post messages, and read or replace the files of the shop. Leave `playground.demo` off on a server that strangers can reach.
