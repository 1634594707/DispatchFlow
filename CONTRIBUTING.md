# Contributing to DispatchFlow

Thank you for your interest in contributing to DispatchFlow.

By participating in this project, you agree to abide by the
[Code of Conduct](CODE_OF_CONDUCT.md).

## Development setup

1. Clone the repository and install prerequisites (JDK 21, Maven 3.9+, Node.js 20+).
2. Start infrastructure:

   ```bash
   docker compose up -d mysql redis rabbitmq
   ```

3. Start the backend:

   ```bash
   cd back
   mvn -pl fsd-bootstrap -am clean install -DskipTests
   bash ../scripts/dev/run-backend-local.sh
   ```

   Do not run `mvn spring-boot:run` directly on the host: `application.yml` ships deliberately
   wrong host defaults (`DB_PASSWORD=changeme`, `RABBITMQ_USERNAME=fsd_user`, port 5673) so a
   misconfigured instance fails loud instead of connecting somewhere unexpected, while the local
   containers use another set of values. `scripts/dev/run-backend-local.sh` aligns them and
   refuses to start against any non-loopback address. `docker compose up backend` needs nothing
   extra because the compose file injects the variables itself.

4. Start the frontend:

   ```bash
   cd front
   npm install
   npm run dev
   ```

See [README.md](README.md) for environment, startup, and quality gate details.

## Branch workflow

1. Create a feature branch from `main`: `feat/your-topic` or `fix/your-topic`.
2. Keep commits focused and write clear commit messages. Use a type prefix such as
   `feat:`, `fix:`, `docs:`, `refactor:`, `test:`, `perf:` or `chore:`.
3. Run tests before opening a pull request:

   ```bash
   cd back && mvn -pl fsd-bootstrap -am test
   cd front && npm run lint && npm run build
   ```

4. Open a pull request against `main` with a concise summary and a **test plan that lists
   the commands you actually ran**. The repository PR template contains the full checklist.
5. Do not commit real credentials, tokens, certificates, production domains or customer
   data. Use the placeholder keys documented in `.env.example` and `.env.production`.

## Code conventions

- **Backend:** Follow existing module boundaries (`fsd-order`, `fsd-dispatch`, `fsd-vehicle`). Domain logic belongs in service layers, not controllers.
- **Frontend:** Vue 3 Composition API, TypeScript, Ant Design Vue. Match existing naming in `src/views/` and `src/api/`.
- **SQL:** Empty databases use the single generated baseline `back/sql/baseline/schema.sql` (version in `VERSION`, checksums in `manifest.json`); never hand-edit it — regenerate with `node scripts/db/build-baseline.js` and verify with `node scripts/db/verify-baseline.js`. The backend reads the packaged `db/baseline/VERSION` unless `FLYWAY_BASELINE_VERSION` is explicitly set.
- **Environment variables:** anything carrying a real credential or per-environment value (keys, passwords, tokens) needs a placeholder line in both `.env.example` and `.env.production`; the real value goes only into a local `.env` and the server's `.env`, never into a tracked file. Pure tuning knobs stay YAML-only with their default in `application.yml`.
- **Scope:** Prefer minimal, focused changes. Do not refactor unrelated code in the same PR.

### Migration discipline

Flyway's empty-database baseline version comes from the packaged `db/baseline/VERSION` (currently V67); `FLYWAY_BASELINE_VERSION` can override it for K8s/CLI. V01–V67 are the frozen historical upgrade chain; they are never replayed for empty databases.

- **Never edit an applied migration.** Changing one makes `flyway.validate` fail with *"Migration checksum mismatch"* and the backend refuses to start (`FLYWAY_ENABLED=true`). Express the change as a new migration instead; the V01–V67 range is frozen in the empty-database baseline and must never receive new content.
- **Name new migrations with a date version**, not a bare sequence: `V2026.12.04.01__add_dispatch_task_retry_index.sql`. See `back/sql/README.md` and run `node scripts/db/check-migration-names.js` before pushing.
- **Migrations are DDL only.** Park geometry (fences, stations, slots, road network) is seeded content and belongs in `back/sql/seed/` as idempotent upserts keyed on business codes, not in `V*.sql`. Iterating map content through migrations is what produced four rounds of "fix/snap/recalibrate/reset" over the same coordinates.
- Verify before pushing:

  ```bash
  docker exec fsd-mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" -N -B -D fsd_core \
    -e "SELECT version,checksum FROM flyway_schema_history WHERE version IS NOT NULL;"' \
    | node scripts/check-migration-checksums.js
  ```

## Reporting issues

When filing an issue, include:

- Steps to reproduce
- Expected vs actual behavior
- Backend logs or browser console output if applicable
- Environment (OS, JDK/Node version, Docker or local services)

## Security

Please do not open public issues for security vulnerabilities. See [SECURITY.md](SECURITY.md).
