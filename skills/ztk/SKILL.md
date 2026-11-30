---
name: ztk
description: Use for the user's tasks and notes through the ztk CLI (Taskwarrior plus a Zettelkasten knowledge base in ~/cerebro) — resuming a task, reading or updating its note, recording a work session, adding a task, looking up notes, or reading a paper.
---

# ztk

ztk keeps tasks in Taskwarrior and notes as Markdown files in the knowledge base. Piped output is JSON. ztk gives you paths. You read, grep and edit the files with your own tools.

## Resume a task

1. Run `ztk info <task>` for the task the user names, or `ztk current` when they name none. It gives the task, its effort, its note path (`note`) and its last three sessions, newest first.
2. Read the sessions, then the note.
3. If the task has an effort, read the effort's note (`ztk effort info <slug>` gives its path). Its Approach and Decisions say how the work is meant to go.

No sessions on a task worked on before may mean its history predates ztk. Look in the **Progress log**: the `## YYYY-MM-DD:` entries in `progress.md` at the knowledge base's root (older ones in `progress-YYYY-Qq.md`). Search them for the task's name. Never write to them.

## Notes

- A task's note is the `note` path printed by `ztk info <task>`, `ztk current`, `ztk add` and `ztk start`.
- Keep the note current: replace what is outdated instead of only appending, and keep what a later session needs.
- Link with `[[wikilinks]]` by file name without `.md`, for example `[[20260204-causality]]` or `[[20260204-causality|causality]]`.
- Link a task by its UUID, for example `[[3143468a]]` or `[[3143468a|Chunked snapshot transfer]]`. The graph then links the two. Never write a task's numeric ID in notes, sessions or summaries: it changes when other tasks finish. `ztk info <task>` prints the UUID.
- `ztk new "<title>"` creates a zettel (one atomic idea, in `zettel/`) and prints its `path`.
- Never edit `journal/` or `summaries/`: ztk writes them.
- Never edit the frontmatter of goals and efforts. Their commands change it.

## Record a session

At the end of a session, run `ztk session add <task> --title "<one line>" --done "…" --now "…" --next "…"`.

- **Done:** what was done.
- **Now:** where things stand.
- **Next:** what comes next.

Each part is a few lines. Details belong in the task note. Any part can be `-` to read it from stdin.

## Look things up

- `ztk search <words…>` finds notes containing every word. Narrow it with `--type zettel,paper` or `--project <Project>`.
- `ztk graph <node>` lists what is linked around a node. A node is a note name, a task ID, `project:<Project>`, a goal ID or an effort slug. Narrow it with `--depth`, `--kind` and `--limit`.
- `ztk list [project]` lists pending tasks by urgency. `ztk week [project]` lists the week's tasks.
- A task's `depends` holds the UUIDs of the tasks that must land before it, and `blocked` tells whether any is still to do. `ztk info <task>` names them. Pick a task that is not blocked.
- `ztk check` reports broken links and plan problems, each with the fix in its hint.
- `ztk goal list` and `ztk effort list` show the plan. `ztk goal info <goal>` and `ztk effort info <slug>` show one goal or effort.
- `ztk summary [period]` shows a week's, quarter's or year's facts.

## What you may run

| On your own | Only when the user says so | Never |
|---|---|---|
| Every read above | `ztk start <task>`, `ztk stop`, `ztk week --add <task>`, `ztk week --drop <task>`: propose the tasks, then run it once the user agrees | `--editor` or `-e` on any command |
| `ztk session add`, `ztk new`, `ztk paper new` | `ztk done <task>`, `ztk review <task>`, `ztk depends <task> <task>…` (also `--drop <task>,…`, `--clear`) | `task` directly, for reads too: `ztk info <uuid>` takes a short UUID |
| Edits to notes with your own tools | `ztk add <description> project:<Project>`: see [Add a task](#add-a-task) | |

## Add a task

The task list holds only work the user chose to do. Add a task only when the user asks for that task.

- Never add follow-ups, deferred work or ideas as tasks on your own. Write them in the task note or in the session's **Next**, and mention them to the user.
- One task holds one piece of work. Never bundle unrelated work into one task. If the request covers several pieces, propose one task each and add them once the user agrees.
- Keep the issue number out of the description. Pass it as `issue:GH-<NUMBER>` instead, for example `ztk add "Fix the leader election" project:Infinispan issue:GH-17015`.
- When the task must wait for others, pass them as `depends:<id>,…`.
- After adding, tell the user the task's ID, short UUID and description.

Goal and effort writes (`ztk goal new`, `ztk goal set`, `ztk effort new`, `ztk effort set`, `ztk effort assign`, `ztk effort unassign`) belong to the `ztk-planning` skill. `ztk summary --write` belongs to `ztk-summary`.

## Read a paper

1. `ztk paper new <pdf> --title "<title>" --venue <venue> --year <year> --authors "<authors>"` files the PDF and creates its note. It prints the note's `path` and the `pdf` path.
2. Read the PDF and write the summary into the note's sections.
3. Pull out each idea worth keeping as a zettel with `ztk new`, linking back to the paper's note.
4. Link those zettels from the task notes that apply them.

## Ask about a paper

1. Get the papers folder from `folder.papers` in `ztk config show`. Each paper is filed at `<venue>/<year>/<slug>.md`, next to its PDF.
2. Find the note by grepping its frontmatter in that folder, e.g. `^(title|authors):.*raft`, ignoring case. For the papers read lately, sort the notes by `date_read`. When only the topic is known, use `ztk search <words> --type paper`.
3. Read the note. Open the PDF next to it (the note's `pdf` field) only when the note does not answer the question.
