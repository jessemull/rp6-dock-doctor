# Review report template

> **AI agents — read this file when:** writing the final report for `pr-review` or `repo-review`.

The report is for the owner to read quickly, answer the decisions, and say "go". Write it from the ledger after `node .agents/review/scripts/check-ledger.js` passes, or after it fails only because the review is honestly `incomplete`. The full record (gates, coverage, evidence, criterion IDs) stays in the ledger and is not repeated here.

## Rules

- **Default to fixing.** A valid improvement that is low risk and does not balloon the code is recommended, including nice items and ones that were there before the change. Recommend leaving something only when it is not a real improvement, or its risk or size outweighs it, and say which.
- If a problem was not seen happening, say "not proven" next to it, and say when it would happen.
- List every item. Never summarize a list away, cut it to the top few, or hide one behind "and more".
- **Never make a product decision.** Anything with more than one reasonable answer that the owner would see or care about goes under Decisions, with a recommendation. This includes wording, layout, colour, behaviour, and whether to fix something at all.
- **The fix list holds only what you can change in the repository.** Device checks, screenshots from the handheld, owner observations, and calls to services you cannot reach go under Not on the fix list.
- Number the fixes once, in one sequence, so the owner can answer by number.
- Use every section, in this order. Write `None.` under an empty one.

## Formatting

The owner scans this; they do not read it through.

- Heading hierarchy: `#` for the report title, `##` for each section, `###` for Must, Should, and Nice. Do not number headings. Put a horizontal rule between sections.
- Decisions and fixes are **tables**, one row each. Never run several labelled fields together in a line or a paragraph.
- Keep a table cell to about ten words. Cut explanation before you cut an item.
- Say `—` in a cell when there is nothing to say, so what does matter stands out.
- Bullets are one line. No paragraph runs past two sentences.
- Plain language. No criterion IDs, confidence scores, ledger wording, or code identifiers the owner has not used.
- At most one link per row, and only when the owner would open it.

---

## Summary

**Verdict** (`approve`, `approve-with-should`, `changes-required`, or `incomplete`) and the reason in one line. Then three bullets: **Code** (how it is better after the fixes), **You** (what you would notice), **Risk** (low, medium, or high, and the riskiest item).

Then the file counts, three numbers with labels and nothing else:

| Files in the change | |
| --- | --- |
| Now | … |
| With every must, should, and nice fix | … |
| With the recommended fixes | … |

## Decisions for you

| Decision | Context | Options | Why |
| --- | --- | --- | --- |
| **D1. …?** | … | A. … **(recommended)**<br>B. …<br>C. …<br>&nbsp; | … |
| **D2. …?** | … | A. … **(recommended)**<br>B. …<br>&nbsp; | … |

One row per decision. **Context** is one to three sentences, as short as possible, that explain the problem well enough to answer without opening anything: what the user does, what goes wrong, and how likely it is or that it was not seen running. The options cell holds all of its options, each on its own line (`<br>`), with one empty line after the last (`<br>&nbsp;`). Do not add a row per option or an empty row. Letter the options A, B, C, with the recommended one first and marked. The last column says why the marked option wins, without referring to another option by letter.

## Fixes

One table each under `### Must`, `### Should`, and `### Nice`.

| # | Problem | Fix | Risk | Needs |
| --- | --- | --- | --- | --- |
| 1 | … | … | Low | D1 |

Add `(old)` to a problem that was there before the change.

## Visual changes from the fixes

Only what the fixes would add or alter for a user. Do not list what the change under review already shows. One row per screen and change.

| Fix | Where | Before | After |
| --- | --- | --- | --- |

Include changes that happen only under a decision's other option, and say which.

## Not on the fix list

"Go" does not include these: checks only the owner or the handheld can do, gates that did not run, and anything left unproven. One bullet each.

## Record

The ledger path and the checker's exit code.

---

## After "go"

- "Fix them all" means the numbered items and nothing else.
- An item waiting on an unanswered decision is left alone.
- If a fix needs something the report did not say (another visible change, another file of consequence, a different behaviour), stop and ask.
- Afterwards, report by item number: done, not done and why, and every visible change made.
