# Template guide

## .github

```
repo/
└── .github/
    ├── workflows/         automated jobs
    │   ├── ci-build.yml
    │   └── ci-cleanup.yml
    └── scripts/           helpers for workflows
```

## Agent instructions

```
repo/
└── AGENTS.md              rules, build, status
```

## Plugin (Claude Code only)

```
plugin-name/
├── .claude-plugin/
│   └── plugin.json        identity card
├── skills/                manual
├── commands/              button: type /name
├── agents/                colleague: reports back
└── hooks/                 automatic rule: when X, do Y
```

## Plugin marketplace (Claude Code only)

```
repo/
├── .claude-plugin/
│   └── marketplace.json   catalogue
└── plugins/
    ├── plugin-one/
    └── plugin-two/
```
