# Restalker - how the parts work together

This page is the map. It is read before anything is changed, and it is updated in the same change.
Every number below has a reason next to it and a list of what depends on it - a number is never changed alone.

## The parts

| Part | What it does | Runs where |
|---|---|---|
| PC program | Watches all stores, buys in its own browsers, hears tracker sites | The owner's Windows PC |
| Phone app | Watches Amazon and (1.1.11) the other stores; buys on Amazon and at the other stores its user switched on; hears tracker apps on the phone | Each Android phone / tablet |
| Relay | Passes sealed words between one person's devices; pools sightings and tracker alerts for everyone; counts devices | Cloudflare (one for all users) |
| Message service (ntfy) | Second road for the same sealed words when the relay cannot be reached; the owner's own reports | Public service, 250 messages a day per home |
| GitHub | Updates for PC and phone, the shared product list, release notes | github.com |

Each device works alone. Linking only adds: one shared product list, "who buys", and speed.

## The lines between devices

| Line | Carries | How fast | Used for |
|---|---|---|---|
| Link channel (sealed, through the relay; ntfy as second road) | Products, caps, Buy on/off, who buys, purchases | Sent the moment something changes (measured 0.3 s); repeated at least every 30 min by the PC | The shared list and the roles |
| Fast line (sealed, through the relay; ntfy as second road) | "Look now" (a device saw stock), the PC's checkout result, the shared lock | Under a second | Racing to the checkout, never two orders |
| Open connection to the relay | Nothing by itself - that it is OPEN is the sign | Closing is known within seconds | "Is that device's program running right now?" |
| Heartbeat to the relay | "I am here" | Every 15 min | Fallback when the open connection says nothing |
| Crowd line (relay, anonymous) | "Product X seen at store S for $Y" (Amazon or another store), tracker alerts | Under a second | Everyone watching X looks at once - at that store |

A change made on one device (Buy switched on, a cap) reaches the others at once. The 15 / 30 / 45 minute numbers
below are only "still here" signs for when nothing changes.

## "Is the PC up?" - one answer, used everywhere on the phone (core/Link.kt)

| Sign | When it says DOWN | Reason for the number |
|---|---|---|
| Goodbye | At once | The PC was stopped on purpose |
| Open connection closed (said by the relay to the person's own devices) | 90 s after it closed, if it did not reopen | The PC retries after 5, 10, 20, 40 s when only its line dropped |
| Nothing heard at all (no post, no heartbeat, no connection) | After 45 min | Post every 30 min + heartbeat every 15 min, each learned up to 15 min late |

The connection sign counts only while the phone's own line is healthy, and only for a PC that has been seen
connected before. A phone that is itself cut off concludes nothing.

What depends on this answer:
- **Who buys** (`desktopBuys`): "PC buys" phones stand by while the PC is up; they take over when it is down (if the owner allowed it).
- **Waiting for the PC's result** before Place your order ("both buy"): only while the PC is up.
- **Phone pace** (`pcWatchesNow`, heard within 25 min): PC up -> each product every 10 min; PC down -> the look setting (default 90 s).
- **The "PC is down" message** (core/PcSilence.kt): 15 min after the takeover, once; once when it is back. No clock of its own.
- **Linked devices screen**.

Known limit: a PC that loses only its line to the relay for more than 90 s, while it can still reach the store, and a
phone may both order once. (Before 1.1.10 the same could happen after 45 min.)

## Looking (phone)

| Kind | What | Cost on the owner's phone | When |
|---|---|---|---|
| Light look | Amazon's list of all offers of one product | 0.9 s, 19 KB | Every turn |
| Page look | The product's whole page (the only place a purchase starts) | 3.9 s, 500 KB | When the list shows an offer at or under the cap; every 10th turn as a check-up (not more than every 15 min); first look after a start |
| Close watch | Light look of one product every 6 s for 3 min | - | After a report: tracker, PC, crowd. At most 8 an hour |

Pace rules, in order: watch hours -> Wi-Fi only -> Amazon asked to slow down -> stand-by (30 min) -> PC up (10 min) ->
battery 50 % (5 min) / 25 % (15 min) -> the look setting. Never less than 6 s between two looks.
Since 1.1.11: plugged in AND on Wi-Fi the stand-by and PC-up paces do not apply (they exist for battery and data) - every device
looks at its own pace at its own offset moments, none waits for another.
The light look switches itself off for 10 min (doubling to 2 h) after 6 unreadable answers, one refusal, or 3 check-up pages that disagree.

## The other stores on the phone (1.1.11: Target, Walmart, Best Buy, GameStop - core/Stores.kt, StoreRun.kt, Engine "storeTurn")

Amazon stays first. A store's page is read by the desktop's own page part for that store (unchanged copy), in the app's browser.

| Number | What | Reason | Depends on it |
|---|---|---|---|
| 8 s | A store page is opened only when the next Amazon look is at least this far away | A store page takes up to about 8 s to open and settle; Amazon must not wait for it | Amazon pace |
| 2x | ... or when that product's page there has not been read for twice its usual time | With many products the next Amazon look is never 8 s away; the stores must not be left out | - |
| 30 s (2 min on battery) | Least time between two store pages | A whole page each time: battery, and no burst at a store from one phone | Data use |
| 15 / 6 / 3 MB an hour (charging on Wi-Fi / on battery / on mobile data) | What the usual round through the stores may spend on their pages; the gap between two pages = the measured cost of a page / this rate (a 300 KB page: 72 s while charging; a 1.5 MB page: 6 min) | The app's own "high data use" alarm is 60 MB an hour (core/Health.kt DATA_MB_H) and watching Amazon takes up to about 25; a page's cost differs by store and device, so it is measured (core/DataMeter "store looks"), not guessed. Not applied to a reported restock or the look after a failed checkout | Health.DATA_MB_H, DataMeter |
| 10 min | Each product at each store | The pace of a backup look; the crowd line brings a restock in under a second in between | - |
| 3x | A page this device could BUY at (product set to Buy, store switched on) comes round three times as often as one it can only tell about | Within the data budget the pages are few; a restock that may be bought must not be the one found late. Nothing is left out (a page counts more the longer it waits) | STORE_BUY_WEIGHT |
| 20 s | A reported restock (crowd line) opens that page at once, but not again within this time | Several devices report the same restock | - |
| 30 min, doubling to 2 h | A store that shows a human / security check: none of its pages | Never answered. Told once a day, and only for a store switched on for buying (a store that is only watched rests quietly; Settings says so). Ends when the user opened that store in the app's browser | - |
| 2 h | A checkout there found the price over the cap | The page showed another price than the checkout | - |
| 6 h, or until the app's browser was used | A store asked for a sign-in or did not take the payment: no checkout there | It concerns the account, not the product | Settings.storeSigninAt |
| 3 tries, after 30 s and 60 s | Checkouts for one restock that did not finish for no clear reason | Then the next restock starts afresh | REST_STEPS (shared with Amazon) |

Not looked at by the phone: while the linked PC is watching (it reads the stores itself, far more often - the phone hears each
sighting on the crowd line), on mobile data unless allowed, while a restock at Amazon is watched closely.

Known limit: a store restock seen by the PC reaches a linked phone on the crowd line, not on the sealed fast line (that one carries
Amazon restocks). With crowd sharing off, the phone learns of it only by its own looks.

## Looking (PC)

Store sweepers (one light reader per store) -> a sighting -> the buying browser looks itself -> buys.
After a tracker alert / crowd / phone report: close watch, every second look at the page with Amazon as the seller.
Amazon's own offer in the offers list at or under the cap is a sighting (it shows there before the product page does).
Since v164 every Amazon reader (the reader browser and the five other browsers) reads an offers list in 3 of 4 of its rounds, each with
its own switch; no request is added. A list sighting goes out at once; the buying browser is sent to the page with Amazon as the seller
for a few seconds, and - when the list carried the offer's own number - some of the other browsers open Amazon's own Buy Now checkout
for exactly that offer (no cart) while the rest go by the product page. A robot check at a checkout is shown in that browser's window
and told once with the Remote Desktop button; it is never answered by the program.

## Buying

- A device buys only what its OWN look at the store's page sees at or under ITS cap. A hint never buys.
- One order per product: the lock is written before Place your order.
- A robot check, a code, a puzzle is never answered.
- Other users: at most 3 purchases per product. Best Buy: never pickup.
- Phone at another store (1.1.11): only at a store its user switched on on that device (none by default); never while a linked PC
  buys (the PC buys at the stores - one store account has ONE cart, two devices cannot race in it); among a user's phones the
  product is claimed BEFORE the cart, for the same reason (at Amazon: right before Place your order). The page must show the same
  product (core/Stores.kt identityProblem: the store's number, the kind of box, the kind of booster, the set, the name - and it
  must not be another product of the user's list; kept true by CoreTests 273 against the page names the PC really read and every
  store link of the central list); the totals are checked like the desktop's (tax up to 12 %, fees up to $6,
  shipping up to $20); a card's security code is never typed; Place order without an answer counts as "maybe ordered" and is never
  pressed twice.

## Reports

| Who | When a report is sent by itself | Where |
|---|---|---|
| Phone | Its self-check finds a fault (data use, looks failing, ...) | Owner's devices: own channel. Others: the relay, anonymous |
| PC | A purchase failed; the hourly health check finds a fault; a part failed its own report (10 min after start, every 6 h) | Same |

At most one every 2 h, the same fault once in 6 h. There is NO regular timed report (switched off in v148).

## Before changing anything

1. Find the row above. Read "what depends on it".
2. Search the code for every user of the number or function, in PC, phone and relay.
3. Say in plain words what was there, why, and what the change does to each user - before writing it.
4. A new number needs its reason in this page.
5. After a start, the PC's report must have no "section failed" line; the phone's CI result lines are read one by one.
