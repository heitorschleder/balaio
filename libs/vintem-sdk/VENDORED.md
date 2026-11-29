# Vendored: vintem-sdk (Java)

This directory is a copy of the Java client from the `vintem-sdk` repository, which is not
published to any package registry. See [ADR 0004](../../docs/adr/0004-vendored-payments-sdk.md).

- Source: `heitorschleder/vintem-sdk`, directory `java/src/main/java`
- Commit: `5f48b4f` (main, after S2 was merged)
- Local changes: none. Fix bugs upstream, then copy again.

Update:

```bash
rm -rf libs/vintem-sdk/src/main/java
cp -R ../vintem-sdk/java/src/main/java libs/vintem-sdk/src/main/java
```

The SDK's own tests stay upstream; this repository tests the integration through the orders service.
