# ADR 0003 · Isolated geocoding provider with PostgreSQL cache

**Status** · Accepted and implemented.

## Context

Geoapify can enrich an editorial workflow, but provider availability, latency
and quotas are outside Qaryati's control. The API needs stable response types
and provider attribution.

## Decision

Use a provider-neutral `GeocodingProvider` with a Geoapify adapter and JDK HTTP
transport. Keep provider credentials external and return only mapped results
and attribution. Configure two seconds to connect and five seconds per
request. Retry eligible I/O or upstream server failures at most once. Timeout
and provider throttling have separate mapped failures. Cache validated
responses in PostgreSQL by provider and normalized query hash, with a default
TTL of 24 hours. Keep the outbound request outside a service transaction.
Restrict the API to authenticated application roles.

## Alternatives and trade-offs

- Calling the provider from controllers couples API DTOs, credentials and error
  handling to one vendor.
- Direct calls without a cache simplify storage but repeat identical requests
  and consume provider quota. An in-memory cache is simple but loses entries
  on restart and diverges across processes.
- The database cache reuses existing infrastructure and survives restarts.
  It adds writes and expiry maintenance. Concurrent misses may still contact
  the provider, and cache TTL does not enforce a distributed request quota.
  The login throttle is a separate control.

## Evidence and verification

- [Provider interface](../../src/main/java/com/qaryati/integration/adapter/GeocodingProvider.java)
- [Geoapify adapter](../../src/main/java/com/qaryati/integration/adapter/GeoapifyGeocodingProvider.java)
- [Provider configuration](../../src/main/java/com/qaryati/integration/config/GeoapifyProperties.java)
- [Cache and error mapping](../../src/main/java/com/qaryati/integration/service/GeocodingService.java)
- [Transport simulations](../../src/test/java/com/qaryati/integration/adapter/GeoapifyGeocodingProviderTest.java)

Use transport simulations for timeout, throttling, server errors and malformed
data. Verify cache hit, expiry and competing writes with approved isolated
storage. Use a separately approved provider request to verify attribution,
network setup and quota behavior. No live result is claimed here.
