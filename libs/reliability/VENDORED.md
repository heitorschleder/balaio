# Vendored: spring-outbox-idempotency-starter

This directory is a copy of the starter from the `spring-outbox-idempotency-starter` repository, which is
not published to any package registry. It gives the orders service its transactional outbox and
idempotent admin writes, and the shipping service its inbox. See
[ADR 0007](../../docs/adr/0007-order-events-over-kafka.md) and, for why the code is vendored,
[ADR 0004](../../docs/adr/0004-vendored-payments-sdk.md).

- Source: `heitorschleder/spring-outbox-idempotency-starter`, directory `starter/src/main`
- Commit: `e2b341a` (main, after S1 was merged)
- Local changes: none. The build file is new (no publishing). Fix bugs upstream, then copy again.

Update:

```bash
rm -rf libs/reliability/src/main
cp -R ../spring-outbox-idempotency-starter/starter/src/main libs/reliability/src/main
```

The tables it needs are copied into each service's Flyway migrations from
`src/main/resources/io/github/heitorschleder/reliability/schema-postgresql.sql`.
The starter's own tests stay upstream; this repository tests the integration through the services.
