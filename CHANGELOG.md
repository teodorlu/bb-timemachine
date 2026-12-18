# Changelog

## Unreleased

- Remove dirty worktrees instead of crashing.
  Thanks [@jeroenvandijk] and [@cjohansen]!
- Worktree deletion after do-at is now optional.
  `:delete-worktree-dir false` keeps the folder around, but detaches the worktree.
  `:delete-worktree false` keeps everything.
  Thanks [@jeroenvandijk]!

[@jeroenvandijk]: https://github.com/jeroenvandijk
[@cjohansen]: https://github.com/cjohansen
