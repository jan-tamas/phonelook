# Phone Look

**Experimental.** An Android app that takes ONE screenshot of the phone it is
installed on, each time its owner taps **Allow** on a question it shows, and
never otherwise.

It is being built so that an AI assistant its owner is talking to can be shown
what is on the phone ("look at my phone") without the owner taking a
screenshot and sending it by hand. This first version only proves the capture:
it keeps the picture on the phone and **has no network permission at all**.

## What it does, exactly

1. Something asks for a look. In this version that is the button "Ask me in
   10 seconds" in the app.
2. A notification appears: *Take one screenshot?* with **Allow** and **Not now**.
   From the lock screen, Allow asks for the unlock first. Unanswered for a
   minute, the question goes away and nothing is taken.
3. One second after a tap on Allow, the screen is captured once, scaled to at
   most 1 600 px on its long side, and saved as a single file in the app's
   private storage, replacing the one before.
4. The app lists what came of each request and shows the last picture. A
   button deletes both.

There is no other path to a capture: no schedule, no remote trigger without
the tap, no capture in the background.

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
settings, and allow notifications. Android greys out the accessibility switch
for an app installed outside a store until you choose *Allow restricted
settings* in the app's App info screen.

## Building

    gradle testDebugUnitTest assembleDebug

A tag `v*` builds a signed release once the repository has two secrets,
`KEYSTORE_BASE64` and `KEYSTORE_PASSWORD`. A version is numbered by the count
of commits, so each release installs over the one before.

## Licence

MIT.
