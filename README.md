# Phone Look

**Experimental.** An Android app that takes ONE screenshot of the phone it is
installed on, each time its owner taps **Allow** on a question it shows, and
never otherwise.

It exists so that an AI assistant its owner is talking to can be shown what is
on the phone ("look at my phone") without the owner taking a screenshot and
sending it by hand. The assistant's side runs on the owner's own server: the
app is paired with that one server, collects its requests, and sends a picture
there, and nowhere else, after a tap on Allow.

## What it does, exactly

1. Something asks for a look: the paired server, or the app's own test button.
   The app listens to the server only while the phone is unlocked with its
   screen on; locked, it is not connected at all.
2. A notification appears: *Show your screen to <assistant>?* with **Allow** and
   **Not now**. It names the assistant the server says is asking, or the
   server itself if it does not say.
   From the lock screen, Allow asks for the unlock first. Unanswered for a
   minute, the question goes away and nothing is taken.
3. One second after a tap on Allow, the screen is captured once, scaled to at
   most 1 600 px on its long side, and sent to the server that asked. A
   test's picture is not sent anywhere.
4. The app lists what came of each request and shows the last picture, kept
   as a single file in its private storage and replaced by the next. A button
   deletes both.

There is no other path to a capture: no schedule, no capture in the
background, and nothing the server can send that takes the place of the tap.

## The server

Any server that speaks the three small routes in [docs/CONTRACT.md](docs/CONTRACT.md):
a pairing link, a request the phone holds open to collect a question, and a
route for the answer. The phone always calls the server, never the other way
round, so the phone needs no open port. Use it over a private network such as
Tailscale.

## Why an accessibility service

Android offers two ways to capture the screen. The screen-sharing permission
shows its own dialog for every session and is made for recordings. A single
still picture without that dialog is available only to an accessibility
service (`AccessibilityService.takeScreenshot`, Android 11 and later), so that
is what this app registers, and it asks for nothing else that such a service
could have: it is sent no events from other apps, may not read window
content, and performs no gestures (`app/src/main/res/xml/capture_service.xml`).

An app that blocks screenshots (banking apps, password managers) is not
captured: Android blacks its window out, and the picture shows only what else
was on screen (tried on a Pixel 7a with Android 17, 0.1.0).

Android's Advanced Protection, when switched on, is reported to allow
accessibility services only to declared accessibility tools. Phone Look is not
one and will not claim to be, so it will not work with Advanced Protection on.

## Installing

Releases are built and signed by GitHub Actions from a tag; install the
release file directly or follow the repository with Obtainium. The app is not
on Google Play.

After installing: open the app, switch on *Phone Look* under Accessibility
settings, allow notifications, and open your server's pairing link on the
phone. Android greys out the accessibility switch
for an app installed outside a store until you choose *Allow restricted
settings* in the app's App info screen.

## Building

    gradle testDebugUnitTest assembleDebug

A tag `v*` builds a signed release once the repository has two secrets,
`KEYSTORE_BASE64` and `KEYSTORE_PASSWORD`. A version is numbered by the count
of commits, so each release installs over the one before.

## Licence

MIT.
