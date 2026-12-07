# Assumptions to review

Decisions taken without asking while working through the backlog on my own (owner request 2026-12-07: "make an
assumption and move forward but document it"). Each one names what I chose, why, and what changing it would take.
Mark a line ✔ (keep) or ✘ (change) and I'll pick it up. Newest last.

## CMB: Combined goals (schema 10, 2026-12-07)

| ID | Assumption | Why | To change |
|----|------------|-----|-----------|
| A-CMB-1 | A combined goal is always an "at least" goal (`MIN_GOAL`), and both parts must be "at least" goals. No "either limit" combinations. | C1 says "met when either is met"; for limits "either under" is almost always true and confusing. | Allow `LIMIT` parts and define "met" for a limit part (end of window under the cap). |
| A-CMB-2 | The combined goal's own amount is a fixed 100 (percent). Its progress is the closest measured part's percent; 100 when either part is met. | The parts have different units (steps, rides, minutes); a percent is the only common number. | — |
| A-CMB-3 | "Today only" and "On a day" are `ONCE` periods with start = due = that day. They run on that day only; after it they are evaluated as of the end of that day and go to the collapsed **Completed** group, reading "Reached" or "Missed". "Do again" there makes a copy for today. | Reuses the one-off life cycle of personal goals (CUS-10, CMB-02 "like a one-off"). | Keep missed dated goals visible for a day longer, or drop "Do again" for them. |
| A-CMB-4 | Parts are measured over the combined goal's window and weekdays even when the original goal is paused or archived. | C8 (measured over the combined goal's period) and C3 (linked live); pausing the original should not silently break the combined goal. | Treat a paused/archived original as "not measured". |
| A-CMB-5 | Only the parts' **reminders** are muted while the combined goal is on (C7). Their limit alerts and "goal reached" celebrations still come. | C7 names reminders; a celebration for reaching 5,000 steps is still true. | Mute celebrations too. |
| A-CMB-6 | The combined goal sends one reminder a day at the shared random time (10:30–18:30, sent until 19:30), only while neither part is met, and only once every part's area has fresh data. | Same window as other goals; never remind on stale numbers. | — |
| A-CMB-7 | Combined-goal notifications are hidden on the lock screen, like personal goals. | A part may be a personal goal whose name is private. | Show them like fitness reminders. |
| A-CMB-8 | Goals gets two tabs, **Goals** and **Combined** (C9), although Direction B (D-5) made Goals one list without tabs. The Add button on the Combined tab opens the combined editor; ⋮ › "Combine two goals" works from either tab. A notification link with domain `COMBINED` opens the Combined tab. | C9 was decided after D-5 and is explicit. | Show combined goals in the one list instead. |
| A-CMB-9 | Parts are picked from existing goals only. Making a new part inside the combined editor (the `part_only` goals the schema already supports) is not built yet, so CMB-05 stays ◐. | Picking existing goals covers "5,000 steps or a ride" with two goals; the inline pickers are a large UI piece. | Build the inline "new goal" pickers. |
| A-CMB-10 | At most two parts (`MAX_PARTS = 2`), as the backlog's v1. A third tap in the editor replaces the first choice. | CMB-01 "2 parts in v1". | Raise `MAX_PARTS`; the table already allows more. |
| A-CMB-11 | Archived combined goals appear in ⋮ › "Archived goals" with personal goals. | Same place as the only other archivable goals. | — |
| A-CMB-12 | Import: a combined goal new to this phone brings its links; a link is written only when both goals exist after the import; a combined goal this phone already has keeps its own links. Export format stays version 1, with the additive `parts` and `partOnly` fields; the golden sample was regenerated. | Additive fields are allowed in v1 (§7); never overwrite local data (DATA-16). | Bump the format version. |
| A-CMB-13 | The combined editor's name is optional; without one the goal is called after its parts ("Steps or Cycling"). | Saves a step; the parts already say what it is. | Make the name required. |
