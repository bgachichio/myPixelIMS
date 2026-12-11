# myPixelIMS · UI and UX critique of mock-up v3 · 2026-12-11

Mode: image and design (critic §2) with the design-critique framework. Target: `mockup/index.html` v3 (nine static screens). Claim: a Kenyan Pixel owner, not a developer, turns on HD calls in one tap, understands what changed, and never loses M-PESA. Defect: anything that makes that user stall, misread a state, or doubt what the app did; a screen that looks finished but has no designed transition into or out of it. Out of scope: the security design (red team note).

## Overall impression

Calm, honest and well-coloured: one status per screen, every claim tagged. The biggest gap is **time**: v3 draws states, not the journey between them. The 30 to 90 s after Apply, the moment the user is most anxious, has no screen at all, and the call check floats on its own. Second gap: **three navigation systems** (hamburger, bottom bar, gear) for an app with one main job.

## Usability

| ID | Finding | Severity | Fix in v4 |
|---|---|---|---|
| U1 | Hamburger, a 3-tab bottom bar and a gear all navigate; "SIMs" tab repeats the SIM cards already on Home | 🔴 Critical | Home is the hub. Bottom bar deleted. Tap a SIM card for its settings, tap the status line for Health, gear for Settings. The hamburger (house rule `designer` §12.7) opens a drawer listing every place |
| U2 | Nothing between Apply and Active: 30 to 90 s of silence while the phone re-registers | 🔴 Critical | New **Applying** screen: a ring that fills as four steps tick (Settings sent, 4G calling registered, *144# answered, Your turn), with a plain countdown "Undone automatically if not finished by 0:90" |
| U3 | The call check is a separate sheet after Active, so users skip it | 🟡 Moderate | It is step 4 of Applying: "Your turn: one call out, one in, one SMS", with All worked / Something failed. Home says "Checked" only after it |
| U4 | Dual SIM: the ring shows SIM 1 only; which SIM the headline means is unclear | 🟡 Moderate | SIM switcher chips above the ring (Safaricom · Airtel), ring and headline follow the chip |
| U5 | Review sheet shows raw key names to every user | 🟡 Moderate | Plain words only; "Show technical details" reveals keys and values |
| U6 | SIM settings: 8 switches at one weight, including ones that cannot work in Kenya | 🟡 Moderate | Two groups: "Works on your network" (open) and "Advanced: depends on your carrier" (collapsed, with the new parity features) |
| U7 | "Review 0 changes" bar is always there, disabled | 🟢 Minor | The bar slides up only when a switch has changed, with the count |
| U8 | Amber means "untested" and also "do this now" (Check now) | 🟡 Moderate | Tags only describe state; actions are always buttons |
| U9 | Setup shows Shizuku status but not how to get there; pairing wireless debugging is the hardest step | 🟡 Moderate | Each unfinished step has one button that opens the right place (Shizuku, Developer options); steps tick themselves when the app sees the change |
| U10 | Health: 7 rows at one weight | 🟢 Minor | To-dos first; passed checks folded into "5 checks passed" that opens |
| U11 | Rollback has a notification but no in-app screen | 🟡 Moderate | **Undone** screen: coral, says what was undone, why, and that calls work on 3G/2G; one button Try again later |
| U12 | Theme is a tag, not a control; no language choice | 🟢 Minor | Segmented control Auto · Light · Dark; Language English · Kiswahili |
| U13 | Bitcoin address has no Copy button (Lightning has) | 🟢 Minor | Copy on both |
| U14 | "Waiting for Wi-Fi" notification has no action | 🟢 Minor | Action "Open Shizuku" |

## Visual hierarchy

- **What draws the eye first:** the ring, correct. In v4 it carries only an icon and one word; the headline sits under it.
- **Reading flow:** ring, headline, SIM cards, one action. Kept.
- **Emphasis:** one filled teal button per screen. v3 broke it once (Health "Save a report" competed with the to-do); v4 makes that a text button.

## Consistency

| Element | Issue | Fix |
|---|---|---|
| Tags | 4 colours, but amber had two meanings (U8) | One meaning per colour, actions never tags |
| Sheets | Two sheet heights with different top offsets | All sheets share one handle, 28 dp corners, one enter motion |
| Headings | Mono headline on some screens, Inter title on others | Mono for the one status line per screen; Inter for screen titles |

## Accessibility

- **Contrast:** checked pairs pass 4.5:1: teal `#007F6E` on white 4.9:1, amber `#7A4F00` on `#FFE7BF` 5.9:1, coral `#B4232A` on `#FFDAD7` 5.1:1, violet `#4F35C9` on `#E6E0FF` 6.1:1, dark-mode teal `#52E0C4` on `#151A2D` 10.5:1, every dark-mode tag 6.6:1 or more (computed with the WCAG formula).
- **Touch targets:** 48 dp for every button and switch row; chips 40 dp tall with 48 dp hit area.
- **Text:** smallest text 12.5 sp (captions); the app follows Android's own font size and display size (a native app; the web font toggle in `designer` §12.2 is replaced by the system setting, which TalkBack users already use).
- **Motion:** every animation has a reduced-motion form (Android "Remove animations"): instant state change, no movement.

## Motion design (new in v4)

| Moment | Motion | Duration and curve | Why |
|---|---|---|---|
| Sheet in / out | slide up from the bottom, scrim fades | 400 ms in `cubic-bezier(.32,.72,0,1)`, 200 ms out | Shows the sheet belongs to this screen |
| Push to a SIM or Health | new screen slides in 8% and fades | 300 ms standard | Depth without a long slide |
| Applying ring | arc grows a quarter per finished step | 600 ms emphasized-decelerate per step | Progress the user can read without words |
| Step ticks | tick draws in, row text darkens | 300 ms, 40 ms stagger | Each step lands one at a time |
| Switch | thumb slides and grows, track fills | 250 ms spring, no bounce | Material 3 switch |
| Pending-changes bar | slides up from below | 300 ms | Appears only when there is something to review |
| Active | ring finishes, the phone icon does one soft pulse | 500 ms, once | The one celebration, never looping |
| Undone | ring empties back | 400 ms accelerate | Undo reads as reversal, not error |

Nothing loops except the waiting arc (a slow sweep while a step is pending), and it stops under reduced motion.

## What works well

- One status line per screen in mono, the rest in Inter: calm and readable.
- Honesty tags on every feature, including "Can't fix" for RCS: rare and trusted.
- The review sheet names the two fears (M-PESA and 112) before Apply.
- The palette: teal, amber, coral and jacaranda violet each mean one thing.

## Priority recommendations

1. **Design the wait (U2, U3).** The Applying screen with the call check as its last step is where trust is won or lost.
2. **One hub, one way back (U1).** Delete the bottom bar; Home is the hub.
3. **Dual-SIM clarity (U4)** and the **Undone screen (U11)**.

All fourteen are made in mock-up v4, which is an interactive prototype (tap through the whole flow in light or dark).
