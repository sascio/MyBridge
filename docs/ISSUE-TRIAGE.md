# Open issue triage

Internal record. Companion to [`CHANGELOG-UNRELEASED.md`](CHANGELOG-UNRELEASED.md).

## What is actually open

Verified directly against the tracker on 2026-12-11: **20 open issues**, all
titled `Nuvio upstream available: <sha>`. There are **no user-reported bug
reports, feature requests or questions open.**

Each is an automated notification from the upstream-watch workflow. It says the
tracked source has commits StreamBridge has not integrated, and carries:

- the `StreamBridge pin` it compared against,
- the `Latest upstream` commit and subject,
- an explicit instruction not to merge automatically.

## Why they are not "resolved"

They are not defects, so there is nothing to fix. The honest options are:

1. **Close one as superseded** — legitimate, but only for notices whose whole
   reported range is now integrated. It was not: this pass integrated one commit
   (`ad3d1ac7b`) out of a 1,258-commit range. Closing them would claim a source
   sync that did not happen.
2. **Leave them open** — accurate. Each still describes real, unintegrated work.

They stay open, and
[`SOURCE-SYNC-MATRIX.md`](SOURCE-SYNC-MATRIX.md) records what the range contains
and what was actually integrated.

## The notices, grouped by pin

| Pin | Notices | Range described |
|---|---|---|
| `89f7d97` | #288, #290 | 0.6.11-beta era |
| `4135f96` | #293–#327 (11 notices) | pre-`1.1.0-beta.4` |
| `6a4c781` (`1.1.0-beta.4`, current) | #376, #383, #385, #391, #416, #424 | current delta |

Every notice from `4135f96` onward is therefore describing the same unintegrated
range, reported repeatedly as the source moved forward. They are duplicates of
each other in substance.

## What a resolution requires

Integrating the remaining range is the only thing that makes these closable.
That is a reviewed, one-commit-at-a-time effort; the ordered shortlist is in
[`SOURCE-SYNC-MATRIX.md`](SOURCE-SYNC-MATRIX.md#remaining-integration-work-recorded-not-silently-dropped).

## Discipline

No issue was closed, and none will be, on the strength of code existing in an
unmerged branch. The two issues that would auto-close from a merged PR are none,
because no open issue describes a defect that was fixed.
