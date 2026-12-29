# Security

- CI secrets (CurseForge API key, release keystore) live only in GitHub Actions
  Secrets (`CURSEFORGE_API_KEY`, `TREE_KEYSTORE_BASE64`,
  `TREE_KEYSTORE_PASSWORD`). Never commit their values; CI fails if a
  secret-like value is hardcoded in a workflow.
- If a key was ever committed to public history, moving it to Secrets is not
  enough: rotate/revoke it at the provider and update the Secret. Rotation of
  the CurseForge key requires the account owner and is tracked as pending
  until confirmed.
