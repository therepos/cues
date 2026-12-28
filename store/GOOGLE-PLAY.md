# Putting Cues on Google Play

Cues will be published free, by threeminuteslab (registered with ACRA), through a Google Play
**organisation** account. Organisation accounts do not have to run the 12-testers-for-14-days test
that new personal accounts need.

Everything Google asks for is below: the steps in order, the text to paste, the answers to
Google's forms, and the pictures in [`images/`](images).

## Steps

1. **Get the D-U-N-S address corrected.** threeminuteslab already has a number: look it up at
   <https://www.dnb.com/de-de/upik-en.html> (country Singapore). It still showed the old address, so
   D&B Singapore was asked to update it on 29 December 2026. Wait until that page shows the same
   name and address as ACRA before step 2: Google copies them from D&B.
2. **Open a Google Play Console account** at <https://play.google.com/console/signup>. Choose
   *Organisation*, pay US$25 once, and enter the D-U-N-S number.
   Google shows the business's legal name, address, developer email and phone number on the store
   page, so use a business email and phone you are happy to show publicly.
3. **Tell Claude the account is open.** The app already has its permanent name,
   `io.github.therepos.cues`, so nothing is renamed again: Claude prepares the upload for the new account.
   A name can never change once the app is on Google Play.
   **Move the name first:** `io.github.therepos.cues` is registered in the owner's free Android
   Developer Console account (limited distribution). It has to be transferred to the Play Console
   account, and Google Play may refuse the app until that is done. The exact buttons are not checked.
4. **Create the app** in Play Console: *Create app*, name `Cues`, language English (United
   States), *App*, *Free*, tick the two declarations.
5. **Stop at "App signing" and tell Claude.** The first time you upload, Google asks which key signs
   the app. Do not accept the key Google offers to create. Choose to use your own key (*Export and
   upload a key from Java keystore*), download the encryption key file it offers and give it to
   Claude, who will set up a one-off build step that makes the file Google asks for. This keeps the
   GitHub APK and the Google Play copy able to update each other.
6. **Try it on your phone first:** *Test and release > Internal testing*, create a release and
   upload `Google-Play-Cues.aab` from the latest GitHub release (the one made in step 3 or later). Add yourself as a tester and
   install it from Google Play.
7. **Fill in the store listing and app content** with the text and answers below.
8. **Before sending for review, give Claude the contact email** to add to the privacy policy.
9. **Publish:** *Production*, create a release with the same bundle, choose countries, and send it for
   review. A first review can take a few days to a week, sometimes longer.

Later updates: every GitHub release carries a matching `Google-Play-Cues.aab`. Upload the newest one
as a new production release. Its version number is always higher, as Google requires.

## Store listing

**App name** (30 characters at most)

```
Cues
```

**Short description** (80 at most)

```
A big clock, your next events and the messages that need you, while you charge.
```

**Full description** (4000 at most)

```
Put your phone on a charger or stand and Cues turns it into a clear bedside or desk clock.

When your phone is charging, standing on its side or upright, and locked, Cues opens by itself and shows:
• A big digital or analog clock, with a second city if you like
• Your next three calendar events
• The messages and emails that need you, from the apps you choose
• A focus timer with short and long breaks

Tap a message to open it, or swipe it away to clear it. Lock touches so a bump does not open anything. Unplug the phone and Cues gets out of the way.

Private by design
Cues works entirely on your phone. It has no internet access, so it cannot send anything anywhere. No ads, no tracking, no accounts.

Easy to set up
A short setup list walks you through notification access (to show your messages) and appear on top (so Cues can open by itself), plus calendar, battery and timer alarms if you want them. Each step says what it is for before it opens the Android setting.

Needs Android 12 or later.
```

**App icon:** [`images/icon-512.png`](images/icon-512.png)
**Feature graphic:** [`images/feature-graphic.png`](images/feature-graphic.png)
**Phone screenshots:** the files in [`images/screenshots`](images/screenshots), in their numbered order.
Tablet screenshots are optional; leave them out.

**Category:** Productivity
**Contact email:** the threeminuteslab email (shown publicly)
**Website:** <https://github.com/therepos/cues>
**Privacy policy:** <https://github.com/therepos/cues/blob/main/PRIVACY.md>

## App content answers

| Google asks | Answer |
| --- | --- |
| Privacy policy | <https://github.com/therepos/cues/blob/main/PRIVACY.md> |
| App access | All functionality is available without any special access |
| Ads | No, my app does not contain ads |
| Content rating | Category: all other app types. Answer **No** to every question. Expected rating: Everyone / 3+ |
| Target audience | 18 and over. Does not appeal to children |
| Data safety | Does your app collect or share any of the required user data types? **No** |
| Advertising ID | No |
| Government app | No |
| Financial features | My app doesn't provide any financial features |
| Health | My app does not have any health features |
| News app | No |

**Why data safety is "No":** Google counts data as collected only when it leaves the phone. Cues
reads notifications and the calendar only to show them on the screen, and it has no internet access.
The store page will then say "No data collected" and "No data shared with third parties", which
matches [`PRIVACY.md`](../PRIVACY.md).

**Permissions:** none of Cues's permissions needs one of Google's permission forms. Exact alarms use
the permission the user switches on (setup step 5), not the one Google restricts. There is no
full-screen alert, background service or "see all apps" permission.

## Pictures

`make-images.py` makes the icon and feature graphic from the launcher artwork and the screenshots
from the Android 16 emulator walkthrough. When the charging screen changes, run it again on the
newest screenshots; the instructions are at the top of the script.
