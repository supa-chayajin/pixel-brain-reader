# How to connect Steam

Problem: the Games tab reads your Steam games, play time and achievements (15.1) with a key you make on
Steam, once. Nothing goes into the build: the key and your profile are typed in the app, on the phone.

How it works:

- **Your own key.** Steam has no sign-in for an app like this one: it gives your account a *Web API key*,
  32 digits and letters from A to F. The app sends it to one address, Steam's `api.steampowered.com`, in a
  header, and only asks three things: your profile's number, your games, a game's achievements.
- **Kept like a password.** It opens no session, but Steam lets a key do more than read: with a stolen
  session it helps to divert trade offers. The app keeps it in the phone's encrypted storage, never in the
  vault, a log or a message, and clears it from the clipboard at *Connect*. Give it to nobody, and never
  type it in a terminal or a chat: both keep what is typed.
- **Your profile's address.** Steam doesn't say whose key it is, so the app asks for both.

Checked on a real account on 30 December 2026. Steam's words move from time to time: look for the same ones
nearby.

## Prerequisites

- The Steam account that owns the games. Steam gives no key to
  [a limited account](https://help.steampowered.com/faqs/view/71D3-35C2-AD96-AA3A), one that has never spent
  five US dollars in its store.
- Your games visible: on Steam, *Edit profile* › *Privacy settings* › **Game details: Public**.

## Connect

1. In the app: **Settings › Games › Steam**, then **Key page**. Sign in to Steam in the browser.
2. Steam asks for a domain name. It isn't checked: type `localhost`, or any name. Accept, confirm in the
   Steam app if it asks, then copy the key.
3. Back in the app, tap **My Steam profile**: your profile opens. Copy its address:
   `https://steamcommunity.com/id/<name>` or `https://steamcommunity.com/profiles/<number>`.
4. Paste both, then **Connect**.

The first sync is a baseline: your games and their minutes are read, and play counts from then on. A game
you've played gets a page when none answers to its name (50 a sync at most), with its achievements in
`## 🏅 Steam achievements` (50 games a sync, those played last first: a long library fills in over a few).
A game you never opened waits in the Games tab's *On Steam, not in your library*, where *Create a page*
makes one. Then it syncs at 23:40 and 06:00, like the consoles.

A game borrowed through Steam Families isn't in the list: Steam only names the ones you own.

## Change the key

Revoke the old one on the key page and make another. In the app, tap **Sync now**: Steam refuses the old
key, and the two fields come back (they also do after the next nightly sync). Paste the new key alone, your
profile is still there, then **Connect**: the play since the last sync is kept. Another profile starts from
a new baseline. *Disconnect* isn't needed: it would take the games out.

## Stop it

- **On the phone:** *Disconnect* forgets the key and the profile, and takes Steam's games out of the
  library: a game a console has too keeps its page, the others wait in the vault. Connect again and their
  pages come back as they were.
- **On Steam:** *Revoke* on the key page. A key that leaked is revoked first, before anything else.

## When it goes wrong

| What you see | Why | What to do |
|---|---|---|
| "A Steam key is 32 digits and letters from A to F." | What was pasted holds no key, or two | Copy the key alone |
| "Steam refuses this key" | It was revoked or replaced, or a character is wrong | Copy it again from the key page, or make another |
| "That isn't a Steam profile's address" | Something else was pasted there, the key maybe | Paste the address; a key pasted there isn't sent |
| "Steam knows no profile named …" | The name isn't the one in the address | Open *My Steam profile* and copy the whole address |
| "Steam shows no game of this profile" | Its games are hidden | **Game details: Public** in Steam's privacy settings, then *Sync now* |
| "This key was made by another Steam account" | Steam then leaves out when each game was played | Make the key signed in to the account that owns the games |
| "Steam asks to wait" | Too many requests | Nothing: the next sync goes on |
