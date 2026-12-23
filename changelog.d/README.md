# Changelog Fragments

Each pull request adds a single fragment file in this directory instead of editing `CHANGELOG.md` directly, avoiding merge conflicts between parallel PRs.

## Convention

Add one file named `<PR-number>.<type>.md`, where `<type>` is one of:

- `added` — new features
- `changed` — changes in existing functionality
- `fixed` — bug fixes
- `removed` — removed features

The file content should be a single Markdown bullet line describing the change, for example:

```markdown
- Add EV range estimation to route planning.
```

CI checks that every pull request adds a fragment file in `changelog.d/`. Add the `no-changelog` label to a pull request to opt out for changes that do not belong in the changelog (such as CI or documentation tweaks).

## Releases

When cutting a release, maintainers run `scripts/build-changelog.sh` manually to fold all fragments into `CHANGELOG.md` and remove the consumed fragment files:

```sh
scripts/build-changelog.sh <version> [YYYY-MM-DD]
```

If the date is omitted, today's UTC date is used.
