# Step 17 audit scripts

These Node scripts (no dependencies) produced `docs/FRONTEND_API_COVERAGE.md` and `docs/STEP17_NAME_CHECK.txt`. They are not part of the app or the build.

They read the **Java source of backend v7** (a read-only extracted copy of the zip) and this repo's `src/`. Each script keeps its folders in constants at the top (`SP` = the folder holding the intermediate JSON, `BACK` = the extracted backend, `FRONT` = this repo): edit those to run them elsewhere.

Order: `cov17-a` (read the controllers: 190 routes) → `cov17-b` (read `src/api`) → `cov17-c`/`cov17-d` (join routes to functions) → `cov17-e` (which screens and roles use each function) → `cov17-f` (writes the coverage table; the `KEPT` map holds the kept-by-decision routes) · `namecheck17` (function/object/field names against the Java controllers and records, with a self-test) · `step17-probe` (live probes of the routes no screen calls; needs the test stack on `localhost:8080`).
