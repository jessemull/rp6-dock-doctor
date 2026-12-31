# Docs and comments (DOC)

**Review kinds:** pr, repo
**Applies when:** always.
**Policy:** `README.md`, `docs/TECHNICAL.md`, `docs/PACKS.md`, `android/app/src/main/assets/input_mirror/README.txt`.

## How to review

For every changed function, re-read the comments around it and confirm they are still true. Search the docs for every changed name, flag, path, mode, or behavior. The owner's rule for comments: a comment states a constraint the code cannot show; it never narrates what the next line does, where the code came from, or why a change is correct.

## Criteria

- **DOC-01** (MUST) Comments in and around changed code are still true. Verify: read them against the new code.
- **DOC-02** (MUST) Factual claims in the docs match the code: commands, paths, flags, file formats, permissions, and modes (for example the node mode in "Hiding the external controller"). Verify: search the docs for each changed name and compare.
- **DOC-03** (MUST) A user-facing change updates the README: what the app does, requirements, install, and what runs as root. Verify: compare the behavior change with the README.
- **DOC-04** (MUST) Comments only state constraints the code cannot show. No narration of the next line, no history ("added for", "used to", "now"), no reviewer talk, no references to agents, plans, or tickets, and no TODO without a tracked issue. Verify: read every added comment.
- **DOC-05** (SHOULD) Comment density and style match the surrounding code. Verify: compare with the rest of the file.
- **DOC-06** (MUST) No agent or planning artifacts are tracked except the shared skills and review standard under `.agents/skills/` and `.agents/review/`, `AGENTS.md`, and one link per skill under `.claude/skills/`. Plans, specs, ledgers, and other tool settings stay untracked. Verify: `git ls-files | rg -n '^\.(claude|agents|cursor|review)/|skills-lock|docs/superpowers'`, confirm every `.agents/` path is under `.agents/skills/` or `.agents/review/` and every `.claude/` path is a symlink into `.agents/skills/`, and that each skill has its link.
- **DOC-07** (NICE) Docs are clear for a reader who did not write the code. Verify: read the changed sections cold.

## Automatic-fail signals

- A doc that states a flag, format, or mode the code no longer uses.
- A comment that narrates the change or talks to the reviewer.
- A tracked agent or planning artifact outside what DOC-06 allows.
