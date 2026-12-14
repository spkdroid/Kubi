# The `.kubi` project format, schema version 1

A project is one UTF-8 JSON file. See
[`examples/add-two-numbers.kubi`](../examples/add-two-numbers.kubi),
[`examples/score.kubi`](../examples/score.kubi) and
[`examples/double.kubi`](../examples/double.kubi).

## Top level

| Field | Meaning |
|---|---|
| `format` | Always `"kubi-project"`. |
| `schemaVersion` | Version of this file layout. Currently `1`. |
| `languageVersion` | Version of the [language rules](language.md). Currently `1`. |
| `projectId` | Stays the same for the life of the project; also keys its autosave file. |
| `name` | The project name. |
| `libraries` | `{ "id", "version" }` for every block library the program uses. |
| `program` | The root block; its `kind` is `kubi.core:program`. |
| `editor` | Presentation: `collapsed` block IDs and which panels are shown. |

## Blocks

| Field | Meaning |
|---|---|
| `id` | Unique within the file, and kept across edits and saves. |
| `kind` | `libraryId:blockName`. |
| `version` | Version of that block's definition. |
| `comment` | Optional note. |
| `properties` | Optional. Name → text. |
| `inputs` | Optional. Slot name → block. A missing name is an empty slot. |
| `regions` | Optional. Region name → list of blocks, in execution order. |

Blocks refer to each other by nesting, with these exceptions:

- **Variables and parameters** are referenced by the declaring block's `id`
  stored in the `variable` property of `Get` (`kubi.core:read`) and `Set`
  (`kubi.core:set`). Renaming a variable never breaks its uses.
- **Functions** are referenced by the Function block's `id` stored in the
  `function` property of `Call` (`kubi.core:call`). Each argument sits in
  `inputs` under the ID of the corresponding Parameter block. Adding, removing
  or retyping a parameter updates every call's expected slots; a stale slot is
  reported as `unknown-part` rather than silently dropped.
- **Runtime objects** (`PropertyKind.BLOCK_REFERENCE`) are referenced by ID too,
  such as the `canvas` property on `kubi.canvas:*` drawing blocks pointing to an
  `Open canvas` (`kubi.canvas:open`) block.

Function definitions live in the Program block's `functions` region
(`RegionContent.FUNCTIONS`); parameters live in a Function block's `parameters`
region (`RegionContent.PARAMETERS`). Older schema-1 files without a `functions`
region load with an empty function list.

## Three kinds of version

- **Schema version**: the shape of the file. Older files are upgraded by
  migrations (`SchemaMigration`), one version at a time. Newer files are refused.
- **Language version**: what programs mean. Newer is refused.
- **Block version**: one block definition. A mismatch is reported on that block
  and prevents building; the file still opens.

## Guarantees

- Saving writes a temporary file and then moves it over the old one, atomically
  where the file system allows, so a failed save leaves the old file intact.
- The project counts as saved only after that succeeds.
- Saving the same project twice gives byte-identical text.
- Blocks from libraries that are not installed are written back unchanged, with
  their recorded library version.
- Damaged files are refused with an explanation: invalid JSON or UTF-8, unknown
  fields, a root that is not a program, duplicate block IDs, nesting deeper than
  500, or a size over 10 MB.

Showing or hiding a panel is stored when you save but does not by itself mark a
project as changed. Collapsing a block does.

## Autosave files

While a project has unsaved changes, the IDE periodically writes a recovery copy
to `~/.kubi/autosave/<projectId>.kubi` with a small `<projectId>.properties`
sidecar recording the original path, name and timestamp. A successful save or an
explicit discard removes both files.
