# Process — project agents

For Dayfold, start with `CLAUDE.md`, `.agents/profile.yml` and
`processes/repo-review-contract.md`. The routing table in `AGENTS.md` lists
the installed responsibilities. The role's `.agents/roles/<role>.md` file
defines its authority. The project profile adds API verification, research
and viability review, platform integration review and native sign-in review
to the shared app set. Keep Dayfold-specific requirements in this repository.

## Invocation and independence

1. Name required roles explicitly. Claude Code and compatible Grok clients use
   the dashed names in `.claude/agents/`. Request the corresponding underscore
   alias in Codex, for example `privacy_security_reviewer`. If a client does
   not expose the adapter, provide the neutral role and bounded evidence to
   an independent reviewer. Report missing review capability as unverified.
2. Use `two-round-review` for the full candidate. Start with the adversarial
   review, add applicable privacy, UI and integration checks, and use
   `review-native-sign-in` when changing sign-in. After corrections give
   a fresh simplification reviewer the exact new candidate. A reviewer
   never applies the author's fixes or approves their own work.
3. An authorized executor runs commands in the project profile and records
   the candidate, environment, test counts, failures and any skipped lanes.
   Read-only agents inspect those results. A screenshot from `verify.ui_snapshot`
   demonstrates one scene. UI changes still require the applicable macOS
   and Linux golden reviews described in `processes/agent-dev-loop.md`.
4. For Shipyard, select the reviewed edition explicitly, bind it to the work
   item and enforce the same review and evidence requirements. Discovering
   the files alone proves neither execution nor permission.

## Placement and maintenance

- Use project adapters for project work. Personal agents are optional.
  `processes/claude-home/` contains historical user-level examples. Avoid
  user-level dependencies on a temporary project checkout.
- Keep reviewers independent of previous sessions. Promote durable defect
  classes and drift findings into `processes/repo-review-contract.md`.
- Change shared roles at the source in the SloopWorks hub. After a reviewed
  release, use `python3 "$HUB/factory/agents/install.py" --target . --plan`,
  inspect the file and gate changes, then install and run `--check`. Check
  the committed installation independently with `python3 .agents/check_pack.py`.
  Avoid editing generated files. The lock records installed content. Tool
  access and the effective model depend on the client and operator policy.

## The rest of the harness config

- **`.claude/settings.json`** (the file is the list; this is the rationale) —
  `allow` pre-approves the read-only inspect/verify commands the agents and
  build loop run, so fewer prompts without widening anything; `ask` marks
  the irreversible or outward-facing commands (force-push, tags — they
  trigger releases —, releases, deploys, prod migrations, `dayfold` writes).
  Deliberately **not** on `git push` or `gh pr merge`: the build loop pushes
  and merges-when-green on its own (`processes/build-loop-prompt.md`, ADR
  0012) and this pass does not change that autonomy. `deny` covers secrets
  files and edits to the operator-owned values file.
  `.claude/settings.local.json` is the per-machine override (gitignored).
- **`scripts/claude-hooks/edit-guards.sh`** (PostToolUse on Edit/Write) —
  one-line reminders for the drift classes that have shipped to `main`; each
  `case` arm in the script is one class and the script is the canonical
  list. It only prints (exit 2 feeds the text back to Claude); it never
  blocks or edits. Self-test:
  `printf '{"tool_input":{"file_path":"'"$PWD"'/apps/api/src/app.ts"}}' | bash scripts/claude-hooks/edit-guards.sh`
  (should print the bundle reminder and exit 2).
- **Skills** — `.agents/skills/` is the harness-neutral source;
  `.claude/skills/*` are symlinks. `two-round-review` orchestrates the
  reviewers; `dayfold-curator` authors content.

## Cost and calibration

Use the smallest set of reviewers covering the declared gates. Record
the actual client and model when available, along with time, rework and
any metered spend. Keep paid fallback off unless explicitly authorized.
After upgrading a client, ask a named project reviewer to quote the first
heading in `CLAUDE.md` and identify the applicable privacy triggers. Verify
the response against this checkout before relying on delegation.
