# pstack skills pack

A portable, agent-agnostic selection from pstack, focused on requirement framing, understanding code, design before code, adversarial verification, and auditable long-running work.

The skill text is the upstream English original, minimally adapted to run outside Cursor. Every local file maps to an upstream file with a GitHub URL, so any wording can be traced and compared.

## Source and traceability

- Upstream project: <https://github.com/cursor/plugins/tree/main/pstack>
- Upstream version: `0.15.51` (<https://github.com/cursor/plugins/blob/main/pstack/plugin.json>)
- File link base used below: `https://github.com/cursor/plugins/blob/main/pstack/`
- Upstream license: MIT (<https://github.com/cursor/plugins/blob/main/pstack/LICENSE>)

All references in this pack point to the GitHub paths above. The local `pstack/` directory is an unmodified snapshot; `pstack-zh-cn/` is its Chinese translation. Use the GitHub URLs as the source of truth when comparing against newer upstream versions.

## Skills

| Skill | What it is for | Upstream source | Local status |
|---|---|---|---|
| [`in-your-own-words`](skills/in-your-own-words/SKILL.md) | Restate the user's goal and problem before starting; expose misreadings before code exists | <https://github.com/cursor/plugins/blob/main/pstack/skills/in-your-own-words/SKILL.md> | Body verbatim; description triggers generalized |
| [`sharpen`](skills/sharpen/SKILL.md) | Make a task deeper, not bigger, then rewrite the prompt | <https://github.com/cursor/plugins/blob/main/pstack/skills/sharpen/SKILL.md> | Body verbatim; description triggers generalized |
| [`reframe`](skills/reframe/SKILL.md) | Find the expert terms for what the user is building and rewrite the request with them | <https://github.com/cursor/plugins/blob/main/pstack/skills/reframe/SKILL.md> | Body verbatim; description triggers generalized |
| [`how`](skills/how/SKILL.md) | Explain how a subsystem works, for a senior engineer | <https://github.com/cursor/plugins/blob/main/pstack/skills/how/SKILL.md> | Adapted: read-only subagent is optional |
| [`why`](skills/why/SKILL.md) | Answer why from commits, PRs, and the written record; cite sources and mark inferences | <https://github.com/cursor/plugins/blob/main/pstack/skills/why/SKILL.md> | Body verbatim |
| [`teach`](skills/teach/SKILL.md) | Run how and why, then weave one plain explanation built up diagram by diagram | <https://github.com/cursor/plugins/blob/main/pstack/skills/teach/SKILL.md> | Adapted: image tool and subagent assumptions generalized |
| [`architect`](skills/architect/SKILL.md) | Sketch types, signatures, and module boundaries before writing code | <https://github.com/cursor/plugins/blob/main/pstack/skills/architect/SKILL.md> | Adapted: arena fallback stated inline |
| [`prototype`](skills/prototype/SKILL.md) | Settle a design or behavior decision with throwaway prototypes and evidence | <https://github.com/cursor/plugins/blob/main/pstack/skills/poteto-mode/playbooks/prototype.md> | Adapted from playbook to standalone skill |
| [`arena`](skills/arena/SKILL.md) | Run N independent candidates on one brief, pick a base, graft the best parts | <https://github.com/cursor/plugins/blob/main/pstack/skills/arena/SKILL.md> | Adapted: model config removed; judge and parallelism optional |
| [`interrogate`](skills/interrogate/SKILL.md) | Adversarial review where only findings proven by a run survive | <https://github.com/cursor/plugins/blob/main/pstack/skills/interrogate/SKILL.md> | Adapted: self-contained; multi-model fan-out optional |
| [`figure-it-out`](skills/figure-it-out/SKILL.md) | Design an auditable workflow when no narrower playbook fits | <https://github.com/cursor/plugins/blob/main/pstack/skills/figure-it-out/SKILL.md> | Adapted: references localized to bundled principles and skills |
| [`show-me-your-work`](skills/show-me-your-work/SKILL.md) | Keep an append-only TSV decision trail and audit it before handing back | <https://github.com/cursor/plugins/blob/main/pstack/skills/show-me-your-work/SKILL.md> | Adapted: transcript and reviewer tooling generalized |
| [`unslop`](skills/unslop/SKILL.md) | Remove AI writing patterns from any prose | <https://github.com/cursor/plugins/blob/main/pstack/skills/unslop/SKILL.md> | Body verbatim; description trigger added |

## Principles

Bodies are copied verbatim from upstream. Frontmatter is trimmed to `name` and `description`.

| Principle | Upstream source |
|---|---|
| [`principle-attack-the-premise`](skills/principle-attack-the-premise/SKILL.md) | <https://github.com/cursor/plugins/blob/main/pstack/skills/principle-attack-the-premise/SKILL.md> |
| [`principle-exhaust-the-design-space`](skills/principle-exhaust-the-design-space/SKILL.md) | <https://github.com/cursor/plugins/blob/main/pstack/skills/principle-exhaust-the-design-space/SKILL.md> |
| [`principle-fix-root-causes`](skills/principle-fix-root-causes/SKILL.md) | <https://github.com/cursor/plugins/blob/main/pstack/skills/principle-fix-root-causes/SKILL.md> |
| [`principle-foundational-thinking`](skills/principle-foundational-thinking/SKILL.md) | <https://github.com/cursor/plugins/blob/main/pstack/skills/principle-foundational-thinking/SKILL.md> |
| [`principle-laziness-protocol`](skills/principle-laziness-protocol/SKILL.md) | <https://github.com/cursor/plugins/blob/main/pstack/skills/principle-laziness-protocol/SKILL.md> |
| [`principle-minimize-reader-load`](skills/principle-minimize-reader-load/SKILL.md) | <https://github.com/cursor/plugins/blob/main/pstack/skills/principle-minimize-reader-load/SKILL.md> |
| [`principle-never-block-on-the-human`](skills/principle-never-block-on-the-human/SKILL.md) | <https://github.com/cursor/plugins/blob/main/pstack/skills/principle-never-block-on-the-human/SKILL.md> |
| [`principle-prove-it-works`](skills/principle-prove-it-works/SKILL.md) | <https://github.com/cursor/plugins/blob/main/pstack/skills/principle-prove-it-works/SKILL.md> |
| [`principle-sequence-verifiable-units`](skills/principle-sequence-verifiable-units/SKILL.md) | <https://github.com/cursor/plugins/blob/main/pstack/skills/principle-sequence-verifiable-units/SKILL.md> |

## References

These are verbatim copies of upstream reference docs. They still mention upstream slash commands as examples; map those to the matching skill in this pack or a plain prompt in your host agent.

| File | Upstream source |
|---|---|
| [`references/prompting.md`](references/prompting.md) | <https://github.com/cursor/plugins/blob/main/pstack/skills/poteto-help/references/prompting.md> |
| [`references/recipes.md`](references/recipes.md) | <https://github.com/cursor/plugins/blob/main/pstack/skills/poteto-help/references/recipes.md> |
| [`skills/show-me-your-work/references/decision-log-template.tsv`](skills/show-me-your-work/references/decision-log-template.tsv) | <https://github.com/cursor/plugins/blob/main/pstack/skills/show-me-your-work/references/decision-log-template.tsv> |
| [`skills/show-me-your-work/scripts/log.sh`](skills/show-me-your-work/scripts/log.sh) | <https://github.com/cursor/plugins/blob/main/pstack/skills/show-me-your-work/scripts/log.sh> |

## Portability changes

Only changes required to run outside Cursor were made. Upstream prose is kept wherever it is host-neutral.

- Frontmatter is reduced to the portable Agent Skills fields `name` and `description`. Cursor-specific keys (`disable-model-invocation`, `icon`, `color`) are removed.
- Cursor agent calls are abstracted: `Task` subagents, `subagent_type`, reasoning levels, model slugs, and `~/.cursor/rules/pstack-models.mdc` are replaced with "use a subagent if the environment supports one; otherwise do the work directly".
- Platform tools are named as optional capabilities with fallbacks: screenshot/control tooling, image generation, worktrees, transcripts, and cross-vendor reviewers.
- Slash commands remain only as trigger words in descriptions. No skill requires one to be invoked.
- Cursor-only workflows are omitted: automations, bugbot, cloud agents, `/loop`, PR babysitting and shipping, worktree cleanup, statechart, and model setup. See the upstream guide at <https://github.com/cursor/plugins/blob/main/pstack/docs/guide/README.md> for those.

## How to use

Each skill is a plain Markdown file with YAML frontmatter. If your agent reads a skills directory (`skills/<name>/SKILL.md`), copy `skills/` into that directory. Otherwise paste a skill file into the conversation or prepend it to the task prompt.

Suggested routing:

| Situation | Skills |
|---|---|
| Vague request, or you cannot name the core problem | `in-your-own-words` first, then `reframe` or `sharpen` |
| About to change unfamiliar code | `how`, then `why`, then `teach` |
| A design choice with several valid shapes | `architect`, then `prototype` or `arena` |
| Need a skeptical review of a diff or design | `interrogate` |
| Long, multi-part, or unattended work | `figure-it-out` with `show-me-your-work` |
| Cleaning up prose or replies | `unslop` |

Prompt baseline (from [`references/prompting.md`](references/prompting.md)): state the goal, a done check that can pass or fail, the proof to show, what you already know, and the real constraints. Leave out the how, a list of skills or steps, and your theory of the cause until the agent restates the problem.

## License

MIT, same as upstream. See [LICENSE](LICENSE) and <https://github.com/cursor/plugins/blob/main/pstack/LICENSE>.
