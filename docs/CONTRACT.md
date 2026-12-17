# What Phone Look expects of a server

Phone Look talks to one server, the one it was paired with, over HTTPS. The
phone always calls; the server never calls the phone. Three things are needed.

## Pairing: a link the owner opens on the phone

    phonelook://pair?c=<code>

`<code>` is URL-safe base64, without padding, of

```json
{"v": 1, "url": "https://your.server:8443", "token": "…"}
```

`url` must be https. `token` is at least 16 characters of letters, digits,
`-` and `_`; it stands for this phone on the two routes below. The app shows
the server's name and stores nothing until the owner confirms.

## Waiting: `GET {url}/phonelook/{token}/wait`

Made only while the phone is unlocked with its screen on, and made again as
soon as it returns. The server holds it open (the app waits up to 70 seconds;
hold for less) and answers

- `204` when nobody asked, or
- `200` with `{"id": "…", "who": "…"}` when someone asks to see the screen. The `id`
  names the question and comes back with its answer. `who` (optional, at most 40 characters) is the
  assistant that asks, and the question on the phone names it; without it the
  question names the server. Hand a question out once.

`401`, `403` or `404` tell the app it is not known there; it says so on its
screen and tries again a minute later. On any other failure it tries again
after 2 seconds, doubling to a minute.

## Answering: `POST {url}/phonelook/{token}/result/{id}`

What came of question `id`, in the header `X-Outcome`:

| `X-Outcome` | Meaning | Body |
|---|---|---|
| `taken` | Allow was tapped and the screen captured, a second later | the JPEG, at most 1 600 px on its long side |
| `denied` | Not now was tapped, or the question swiped away | empty |
| `unanswered` | nobody tapped within 60 seconds | empty |
| `locked` | the phone was locked when the question arrived | empty |
| `refused` | no capture, for the reason in `X-Why` (ASCII, at most 200 characters) | empty |

With `taken`: `X-Screen` is the screen's own size, e.g. `1080x2400`, and
`X-Black: 1` is sent when at least 90 % of the picture is black, which is how
Android returns an app that blocks screenshots.

Any `2xx` means the answer was taken. `410` means the server had stopped
waiting for it. The app does not send an answer twice.

## What the server must not expect

A picture without a tap. There is no request, header or setting that makes
the app capture without the owner tapping Allow on the phone.
