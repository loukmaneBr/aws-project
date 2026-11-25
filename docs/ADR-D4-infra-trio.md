# D4 checkpoint — the infra trio on a single VM (BUILD_PLAN_V3 Phase 28)

ADR-010's bound trigger (D4): at the first real deployment, re-evaluate whether the three infra services
— **config-server**, **discovery-server (Eureka)**, **api-gateway** — still earn their place on a
single-VM Docker Compose deployment, or should be folded into static config / Compose DNS.

## Decision: keep all three, for now.

| Service | Keep? | Why |
|---|---|---|
| api-gateway | **Keep** | It is the security boundary and the single public port — JWT validation, identity-header injection, CORS, rate limits. Single-VM changes none of that; it is load-bearing, not infra overhead. |
| config-server | **Keep** | Centralizes `config-repo` across services and gives the prod-profile / OTLP / readiness config one home. Folding to per-service static config is possible on one VM but buys little and touches every service's config loading. Cost of keeping: one small container. |
| discovery-server (Eureka) | **Keep — fold candidate** | On one VM, Compose DNS already resolves service names, so Eureka is the most redundant of the three. But every `@LoadBalanced` client and the gateway route table resolve via discovery today; folding means rewiring them to static hostnames — a real refactor, little single-VM benefit, some risk. |

**Boring-first (ADR-010): don't refactor working infrastructure for marginal gain.** All three work,
are cheap on one VM, and keep dev/staging/prod identical (the same wiring everywhere). Folding Eureka is
the one worthwhile future simplification — but not worth doing blind, so it waits for a trigger.

## Revisit trigger

Fold discovery (and reconsider config-server) if any of:

1. the infra trio becomes a measurable share of the VM's resource budget under Phase-30 load;
2. startup-ordering / discovery flakiness causes a real incident;
3. a move to a container PaaS makes Compose DNS or the platform's own discovery the natural resolver.

Until then: **keep, documented.**
