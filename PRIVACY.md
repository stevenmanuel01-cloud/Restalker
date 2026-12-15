# Restalker privacy policy

Last updated: December 15, 2026

This policy covers **Restalker Mobile** (the Android app) and the **Restalker PC program**. Restalker watches products in online
stores (Magic: The Gathering products on Amazon and, from version 1.1.11 of the app, at Target, Walmart, Best Buy and
GameStop) and tells you when one is back in stock at or under the price you set. It watches
products, never people.

## The short version

- There is **no account**. Restalker never asks for your name, email address, phone number or location.
- Your product list, price caps, settings and purchase history stay **on your own device**.
- Restalker has **no ads**, sells nothing, and gives nothing to advertisers or data brokers.
- Your passwords and payment details are typed into the store's own pages (Amazon's - and another store's only if you sign in
  there). Restalker does not read, keep or send them.

## What stays on your device

Your products and price caps, your settings, the app's log, what the app bought for you (product, price, time, Amazon's order
number), and - if you signed in to Amazon or another store inside the app - that store's sign-in cookies, kept by the app's
built-in browser exactly as a normal browser keeps them. Removing the app (or Android Settings > Apps > Restalker > Storage > Clear storage) erases all of it.

"Save my data" (Settings > Help and about) writes this - without any store's sign-in - into one file, in the place you choose on
your device. The file is sent nowhere; it is yours to keep, load again, or delete.

## What leaves your device

**1. A device code and "I am here".** The first time it runs, Restalker makes up a random code for this device. It is not tied to
your name, your Google account, your phone number or the phone's hardware. While Restalker is running it tells the Restalker relay
(our server, run on Cloudflare) that the device with this code is active. That is how the "stalkers active now" number is counted.
The relay keeps the code and the time it was last heard, and deletes both once the device has not been heard for 90 days.

**2. Crowd sightings (on by default; switch off in Settings).** When your device sees a watched product for sale, it shares the
sighting so others get alerted sooner: the store, the store's product number, the price, the time, and the device code. Nothing
about you.
Sightings are kept for up to 2 hours on the live line; confirmed restocks (product, price, time, how many devices saw it) are kept
for up to 60 days and may be posted on the Restalker Discord server.

**3. Linking your own devices (only if you link them).** When you link a phone, tablet or PC with a link code, they exchange your
product list, settings and what is running, through the relay. Every message is **sealed on your device with your link code
before it is sent** - the relay cannot read it, and neither can we. Sealed messages are deleted after at most 12 hours. Older
versions, and times when the relay cannot be reached, pass the same sealed messages through the public message service ntfy.sh.

**4. Problem reports (your choice).** If you allow it, or when you tap "Send a report", Restalker sends a report so a problem can
be fixed: the app's log, your product list, what the app bought (with the stores' order numbers removed), the app's version, and the
phone's model and Android version. The PC program's report is the same kind of thing for the PC (its log, your product list and
settings, what it bought); the PC program takes the stores' order numbers out as well (since version 166). No name, address,
password or card. Reports are read by the developer, may be passed to a
private developer channel (Discord, ntfy.sh), and are deleted from the relay after 30 days. The Google Play edition asks you first
and sends none until you say yes; you can change your answer any time in Settings > Help and about.

**5. Product suggestions.** If you add a product that is not in Restalker's catalog, its store product number and name may be sent
to the relay as a suggestion for the catalog (kept up to 90 days). From version 1.1.20: if you change a product's page at a store
("Change link"), that page's address and the product number are shared with your own linked devices (sealed between them) and,
only if you share with the Restalker crowd, sent to the relay as a suggestion (kept up to 30 days); if the staff approve it, it
becomes that product's link for everyone. Nothing else goes with it.

**Central settings.** The app reads a small settings file from Restalker's project home at start and every half hour (which
apps count as tracker apps, the stores' own page addresses, and switches that can pause a feature for everyone). It is only
read: nothing about you or your device is sent to get it, and it is used only when it carries Restalker's signature.

**6. Looking at store pages.** To check stock and prices, your device loads the product pages from the store, the same way a
browser would: amazon.com, and - for products that are also sold there - target.com, walmart.com, bestbuy.com and gamestop.com
(in the app: Settings > Other stores > "Look at the other stores" switches those four off). Each store sees the requests made to
it, and, if you signed in there, that they come from your account. A product's "market price" link opens tcgplayer.com in your
browser.

**7. Buying (off unless you switch it on).** If you switch on buying for a product, the app places the order on Amazon's own pages
inside its built-in browser, with the account you signed in to there and the address and payment method saved in that Amazon
account. At Target, Walmart, Best Buy and GameStop it does the same only for the stores you signed in to and switched on yourself
(Settings > Other stores; all off until you do). Restalker does not see or keep your card number or password, and it never types a
card's security code: if a store asks for one, you finish that order yourself. The order is between you and the store.

**8. Catalog and updates.** Restalker downloads its product catalog and a small settings file from GitHub. The edition downloaded from GitHub also checks
GitHub for new versions; the Google Play edition is updated by Google Play. GitHub, Google and Cloudflare see your internet
address when your device contacts them, as with any website.

**9. Alerts through ntfy (only if you set it up).** The PC program can send alerts to the ntfy app on a phone. The alert text
(product, price, link) then passes through ntfy.sh on a private channel name made up on your PC.

**10. Connecting your Discord (only if you do it).** If you join the Restalker Discord and connect it to the app with the one-time
code, the relay keeps your Discord user number and display name next to your device code, so the server can show which members
take part. To have that connection removed, ask on the Discord server or write to the contact below.

**11. Links to stores.** A link that takes you to a store may one day be a commission link: the store, or the company that runs
its partner links, then learns that the visit came from Restalker, and Restalker may earn a commission (your price is the same).
Such a link is always marked "paid link". No link is one today, and a link to Amazon inside the app never is.

## Who receives data

| Service | What it gets | Why |
|---|---|---|
| Cloudflare (hosts the Restalker relay) | Device code, activity time, sightings, sealed link messages, reports you allowed | Runs the server |
| ntfy.sh | Sealed link messages (fallback), alerts you set up | Message delivery |
| Discord | Confirmed restocks (no device or person named); reports you allowed, in a private developer channel | Community alerts; fixing problems |
| GitHub | Requests for the catalog and (GitHub edition) new versions | Downloads |
| Amazon, Target, Walmart, Best Buy, GameStop | The page requests your device makes to that store | Checking stock and prices; your orders |

Nothing is sold. Nothing is shared for advertising. All of it travels over encrypted connections (HTTPS).

## Permissions the app uses

- **Internet / network state** - to look at store pages and reach the relay.
- **Notifications** - to alert you.
- **Notification access (optional, off until you switch it on)** - "Trackers on this phone": if you allow it in Android's own
  "Notification access" screen, Restalker hears the notifications of the other apps on this phone for one purpose only: to see
  whether one is a restock alert about a product you watch (then it looks at that product at once). From version 1.1.19 only
  tracker apps are read: the restock-tracker apps Restalker names (TrackaLacker, HotStock, and any it adds to that list later), any app whose own name says it is a
  restock tracker, and apps you add yourself in Settings - each with a switch. A notification of any other app is dropped
  unread; only that app's name is seen, so that you can add it as a tracker if you want. A tracker app's notification
  is checked in memory and dropped: its words are never stored and never sent anywhere. What can be passed on is only this: the
  product, the tracker app's name and the price in the alert - to your own linked devices (sealed between them), and, only if you
  share with the Restalker crowd, to the relay, which tells the other Restalkers watching that product to look too. Switch the
  whole thing off any time in the same Android screen.
- **Running in the background (foreground service), start after restart, keep awake** - so watching continues while the app is
  not on screen. It runs only after you tap Start, always shows a notice while it runs, and stops when you tap Stop.

- **Camera** - only while you scan the link code (a QR code) shown by your PC or other device, and only if you choose to scan.
  The picture is read on the device for the code and is not saved or sent anywhere. You can type the code instead.

The app does not use your location, contacts, microphone, photos, files, messages or call log.

**No place is kept or sent.** A store's own page shows the place the store uses for you (a town, a ZIP code, your store). Restalker
(the app and the PC program) does not keep that in its records and does not put it into any report: the words of a page that could
not be read are not recorded at all - only a plain reason (blocked, not found, sign-in needed, cut off).

**No account name from a tracker's page is kept or sent (PC, since version 172).** When the PC program could not switch on a
tracker's browser alerts by itself, it used to write the buttons and words of that page into its log as evidence - and on a page
where you are signed in, those can include your user name and e-mail address there. Since version 172 only the buttons and fixed
phrases about alerts and signing in are kept, such parts of older log lines are left out when a report is made, and any e-mail
address in a report is blanked.

## Keeping and deleting

Everything the relay holds expires by itself, at the times given above for each kind of data. You can stop sending at any time:
switch off "Share with the crowd" and automatic reports in Settings, unlink your devices, or remove the app - what is on your
device is erased with it, and what the relay still holds runs out on its own.

## Children

Restalker is not directed at children under 13 and does not knowingly collect data from them. Buying requires an account at the store,
which the stores offer to adults only.

## Changes

If this policy changes, the new version is posted on this page with a new date.

## Contact

Restalker is made by an independent developer. Questions about this policy or your data:
restalker101@gmail.com

Restalker is not affiliated with, endorsed by or sponsored by Amazon, Target, Walmart, Best Buy, GameStop, Wizards of the Coast,
TCGplayer, Google, Discord or ntfy. Magic:
The Gathering is a trademark of Wizards of the Coast LLC.
