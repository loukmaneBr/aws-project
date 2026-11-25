# load/ — the Phase 30 performance rig

A repeatable [k6](https://k6.io) load rig that models a tutoring centre's honest daily profile through the
public gateway. It is a tool, not a one-off.

- **Script:** [`k6/aulara-load.js`](k6/aulara-load.js)
- **Targets, seeding, how to run, how to act on findings:** [`../docs/PERFORMANCE.md`](../docs/PERFORMANCE.md)

Quick start (dev stack):

```bash
k6 run -e BASE_URL=http://localhost:8080 \
       -e ADMIN_EMAIL=admin@aulara.local -e ADMIN_PASSWORD=admin-change-me \
       load/k6/aulara-load.js
```

k6 is not a build dependency — install it only on the box that runs the load (staging/operator).
