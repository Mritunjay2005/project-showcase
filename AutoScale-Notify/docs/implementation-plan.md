# AutoScale Notify — Implementation Plan

> **Current status: Stage 1 complete — awaiting owner review (2026-12-23).**
> Stage 0 was approved by the owner ("YES PROCEED") and Stage 1 delivered the
> Python package scaffold, configuration/logger/errors, models, pure event
> normalizer, synthetic fixtures and unit/contract tests (see §12 evidence log).
> No Terraform, CI workflows, AWS resources, Git commits, pushes or notifications
> exist yet. Stage 2 starts after the owner reviews Stage 1 and resolves the
> remaining decisions in §11 that affect Stage 2+ (for example notification
> recipients and plain-text email acceptance).

## 1. How to read this plan

- Work proceeds stage by stage; a stage is **not** marked complete without observed
  command output or other verifiable evidence (recorded in the evidence log).
- Anything that creates/modifies chargeable AWS resources, sends real
  notifications, enables SMS or other paid features, pushes to GitHub, publishes
  the repo, or runs `terraform apply`/`destroy` is a **hard stop** requiring the
  owner's explicit approval for that exact operation, environment, account, region,
  resources, cost, risks and rollback. Use
  `.opencode/skills/aws-terraform-engineering/references/approval-gate-checklist.md`.
- Local unit/contract tests use mocks, fakes and Moto only. They must never reach
  the network or send real email/SMS/Slack/Teams messages.
- No stage may weaken the guardrails in `AGENTS.md` or the design in
  `docs/architecture.md`, `docs/cost-estimation.md` and `docs/event-schemas.md`
  without recording an ADR and getting owner agreement.

## 2. Stage 0 evidence (completed 2026-12-23)

| Item | Evidence / result |
| --- | --- |
| Tooling check | Present: Terraform 1.12.2, AWS CLI 2.32.32, git 2.49.0, gh 2.100.0, OpenCode 2.6.4, Python 3.13.2. Missing locally: `uv`, `ruff`, `tflint`, `checkov`, `make`. |
| AWS identity (read-only) | `aws sts get-caller-identity` → account `602423288906`, IAM user `terrafoem`. Local profile region `us-east-1` (design default is `ap-south-1`; commands must pass region explicitly). |
| AWS permission observations | `pricing:GetProducts`, `iam:ListAttachedUserPolicies`, `iam:ListUserPolicies` returned `AccessDenied`. No IAM changes made. Deploy permissions not yet confirmed. |
| Pricing research | Public `ap-south-1` price lists and AWS pricing/FAQ pages fetched 2026-12-23; unit prices and assumptions recorded in `docs/cost-estimation.md`. |
| Event/service research | EventBridge reference, Auto Scaling/instance-refresh/CloudWatch/CAD docs, Budgets best practices, SNS email/SMS and Teams Workflows behavior fetched 2026-12-23; compiled in `docs/event-schemas.md`. |
| Design deliverables | `AGENTS.md`, `.opencode/skills/aws-terraform-engineering/SKILL.md` (+ approval checklist), `docs/architecture.md`, `docs/architecture-diagram.mmd`, `docs/event-schemas.md`, `docs/cost-estimation.md`, this plan. |
| Repository observation | `AutoScale-Notify/` is currently a subfolder of `project-showcase` (remote `Mritunjay2005/project-showcase`, branch `main`, HEAD `e7b235b`), not a standalone repository. Decision required (see §8). |
| Existing README | Left untouched; it makes stale CloudFormation/RDS claims and will be rewritten in Stage 9. |
| Not done (correctly) | No source/Terraform/workflows/CI files, no `terraform init/plan/apply`, no AWS changes, no notifications, no git commit/push. |

## 3. Delivery stages at a glance

| Stage | Scope | Gate before starting | Exit evidence |
| --- | --- | --- | --- |
| 0 | Discovery, architecture, plan, cost estimate | — | This document set + owner review |
| 1 | Python scaffold, tooling, config/logger/errors, models, normalizer + fixtures/tests | Owner approves Stage 0 & decisions | `uv run ruff check .`, `ruff format --check .`, `uv run pytest` green locally/CI |
| 2 | Enrichment, dedupe, pipeline, providers, templates, router, handlers, build script | Stage 1 complete | Unit/contract tests green; zip builds; no network |
| 3 | Terraform bootstrap + core modules + dev/prod roots (core resources) | Stage 2 complete | `terraform fmt -check -recursive`, `init -backend=false`, `validate`; TFLint/Checkov |
| 4 | Cost modules, optional modules (DynamoDB, SMS flag, workload alarms), environment wiring, policy review | Stage 3 complete | fmt/validate/TFLint/Checkov/plan (no apply) |
| 5 | GitHub Actions (pin actions, OIDC, plan→approval→apply), scripts, security workflows | Stage 4 complete | Workflows lint/validate; contract checks; no AWS calls from PRs |
| 6 | Owner-approved bootstrap and dev deployment, secrets setup, live verification | **Explicit approval per operation** | Approved apply outputs, verification report, captured real Budgets/CAD samples (no real notifications unless separately approved) |
| 7 | Production readiness and (optional) prod deployment | **Separate explicit prod approval** | Prod plan reviewed, applied only if approved, verified |
| 8 | Hardening, ops runbooks, scripts/CI parity, coverage and security review | Stages 1–5 (+6/7 if deployed) | Full local/CI suite, scripts help output, runbooks, updated risk log |
| 9 | README rewrite, docs finalization, pre-publish checklist, final review | Stage 8 complete (+ any approved deployment evidence) | Docs consistent; pre-publish checklist signed; publish only with approval |

## 4. Detailed stage plans

### Stage 0 — Discovery and design (complete, approved)

Deliverables listed in §2. The owner reviewed the Stage 0 package and replied
**"YES PROCEED"**, approving progression to Stage 1. Remaining decisions are
carried forward in §11 (non-blocking for Stage 1 code, required before the
affected Terraform/CI/deployment work).

### Stage 1 — Project scaffold, core models and normalizer (complete)

**Goal:** a working Python 3.12-compatible package skeleton with pure, testable
event parsing.

Work items:

- [x] Initialize project tooling: `pyproject.toml` (Python `>=3.12,<3.13`,
      target runtime 3.12), `uv.lock`, Ruff config, Pytest config, coverage
      config (`fail_under = 90`), `.gitignore` (exclude `.terraform/`,
      `*.tfstate*`, `*.tfplan`, `.env`, `backend.hcl`, `build/`, `.venv/`),
      `.python-version` = 3.12.
- [x] Runtime dependencies: `Jinja2` only (pinned in `uv.lock`); `boto3` comes
      from the Lambda Python 3.12 runtime and is a dev/test dependency only.
- [x] Create package layout exactly as specified in `AGENTS.md`:
      `src/autoscale_notify/{handlers,services,providers,templates,models,utils}`
      with `__init__.py` files. Handler/service/provider/template files may start
      as typed stubs only if needed; no dead code merged.
- [x] `utils/errors.py`: base `AutoScaleNotifyError`, `PermanentError`,
      `TransientError`, `ValidationError`, `EventValidationError` (subclass of
      `ValidationError`/`PermanentError`), `UnsupportedEventError`,
      `ConfigurationError`, `ProviderError` (with `retryable` flag),
      `EnrichmentError`.
- [x] `utils/logger.py`: structured JSON logger; context fields; redaction
      filter/helper for keys such as `webhook`, `token`, `secret`, `password`,
      `authorization`, `phone`, `email`, `message`, `body`, `url`,
      `slack`, `teams`; redaction is defense-in-depth. No raw event logging.
- [x] `utils/config.py`: typed settings loaded from environment; validation with
      clear errors; no network/AWS calls at import time; channel flags, severity
      thresholds, SSM parameter names, region, log level, feature flags.
- [x] `models/events.py`: typed normalized event models per source/event type
      (frozen dataclasses; no extra dependencies).
- [x] `models/alerts.py`: `Alert`, `ResourceRef`, `EnrichmentStatus`, `Severity`
      enum (`INFO`, `WARNING`, `CRITICAL`), serialization helpers.
- [x] `services/event_normalizer.py`: pure functions for EventBridge envelope,
      SNS/budget payload, ASG/EC2/CloudTrail/CloudWatch/CAD events, plus
      `event_type` and severity classification. Pure helper for redacting/safe
      extraction. Unknown types → `UnsupportedEventError` (structured drop result
      to be logged by handlers in Stage 2).
- [x] `tests/fixtures/`: synthetic JSON events for every covered `detail-type`
      (no real account IDs/emails/URLs/phone numbers; documentation-style
      placeholders).
- [x] Unit + contract tests: fixture → normalized event → expected alert fields;
      missing required fields → validation error; extra fields tolerated;
      missing budget spend → `None` never fabricated; severity table coverage.
- [x] Dev commands working locally where tools exist and documented for CI.

**Exit criteria:** lint, format check and unit/contract tests pass with no network
access; test coverage threshold (90% for `services/`, `providers/`, `utils/`,
models) passes; no test performs real HTTP/SNS.

**Stage 1 evidence (2026-12-23):** `uv sync --frozen` (uv 0.14.0, Python
3.12.16) checked 53 packages; `uv run --frozen ruff check .` → `All checks
passed!`; `uv run --frozen ruff format --check .` → `29 files already
formatted`; `uv run --frozen pytest -q` → `204 passed`; `pytest --cov
--cov-report=term-missing` → `Total coverage: 98.54%` (required 90.0% reached);
`uv run --frozen pip-audit` → `No known vulnerabilities found` (project package
`autoscale-notify` skipped as not on PyPI). Local execution used Python 3.12.16
provisioned by uv; target runtime remains Python 3.12.

### Stage 2 — Enrichment, routing, providers, handlers

Work items:

- [ ] `services/tagging.py`: injectable clients for Resource Groups Tagging API,
      EC2 and Auto Scaling; per-invocation caching; best-effort degradation with
      `enrichment_status` (`ok`/`partial`/`degraded`/`skipped`); never fail the
      alert because enrichment failed; timeouts bounded.
- [ ] `services/deduplication.py`: deterministic dedupe keys per event type
      (include event ID/activity ID/instance refresh ID/alarm name+state
      transition timestamp/budget name+notification type+threshold+period/anomaly
      ID as appropriate); injectable store; no-op when disabled; DynamoDB
      conditional `PutItem` with TTL and release-on-failure helper.
- [ ] `services/pipeline.py`: shared orchestration for the three processors
      (normalize → dedupe → enrich → classify → Alert → async invoke dispatcher),
      permanent vs transient error handling, partial batch failure output.
- [ ] `services/notification_router.py`: channel selection by enable flag and
      minimum severity; template choice (`infrastructure.html`, `cost.html`,
      `alarm.html`); per-provider error isolation; structured outcome summary;
      no secret/message-body logging.
- [ ] `providers/base.py`: stdlib `urllib.request` transport wrapper, URL
      validation (HTTPS, host allowlist exact/dot-boundary suffix, no userinfo,
      port 443), bounded retries with jittered backoff, `Retry-After` on 429,
      4xx permanent, secret-safe error messages, injectable sleep.
- [ ] `providers/slack.py`: Block Kit message with top-level `text` fallback;
      success = HTTP 200 and body `ok`.
- [ ] `providers/teams.py`: Adaptive Card inside the Workflows `message`
      envelope with `attachments`; no `Action.Submit`; verify allowlisted host
      suffix and success codes against current Microsoft docs.
- [ ] `providers/sns_email.py`: render Jinja2 HTML template (autoescape), convert
      to readable plain text with stdlib HTML parser; subject ≤100 characters,
      single line; publish to `alerts-email` topic.
- [ ] `providers/sns_sms.py`: E.164 validation, ≤160-character message with safe
      truncation, `SMSType=Transactional`, disabled by default; phone numbers only
      from SSM SecureString; no logging.
- [ ] `templates/{infrastructure,cost,alarm}.html`: clean, responsive,
      autoescaped Jinja2; "not reported" for missing values; no external images,
      scripts or tracking.
- [ ] `handlers/{infrastructure,cost,alarms,dispatcher}.py`: thin entry points,
      lazy boto3 clients, partial batch response (`batchItemFailures`), async
      dispatch payload validation.
- [ ] `scripts/build_lambda.py`: builds `build/` zip(s) including package,
      templates, pinned Jinja2 dependency; deterministic contents; no secrets;
      works offline after `uv sync`.
- [ ] Tests: Moto for SQS/SNS/DynamoDB; fake HTTP transport for Slack/Teams; unit
      tests for templates/plain-text conversion; HTML escaping/XSS tests; no real
      webhook or notification.

**Exit criteria:** all processors and dispatcher covered by tests; build script
produces zip(s); no network calls in tests; handler timeouts/memory constants
match Terraform config.

### Stage 3 — Terraform bootstrap and core modules

Work items:

- [ ] `terraform/bootstrap/`: S3 state bucket `autoscale-notify-tfstate-<account-id>`
      (configurable name), versioning, SSE-S3, Block Public Access (all four),
      bucket owner enforced, TLS-only policy, noncurrent version expiration
      (90 days), `prevent_destroy` lifecycle? (decide; default protection for the
      state bucket), outputs. Local bootstrap state kept out of git
      (`bootstrap.tfstate`, ignored); document secure storage.
- [ ] Optional OIDC resources in bootstrap (or separate guarded root) for GitHub
      Actions deploy roles `dev`/`prod`, scoped trust policies to repo/branch/
      environment; `prod` role assumes only via GitHub Environment with required
      reviewers. Decide final layout with owner (see §8).
- [ ] Modules with `main.tf`, `variables.tf`, `outputs.tf`, `README.md`:
      `sqs`, `sns`, `secrets`, `iam`, `lambda`, `eventbridge`, `cloudwatch`
      (stage 4 adds `budgets`, `cost-anomaly`, `dynamodb`). Every module: typed
      variables with descriptions, validation, sensitive flags, tags.
- [ ] `terraform/environments/dev` and `prod`: `versions.tf` (Terraform = 1.12.2,
      AWS provider = 6.75.0, committed `.terraform.lock.hcl` for supported
      platforms), `backend.tf` (`backend "s3" {}`), `backend.hcl.example`,
      `providers.tf` with `default_tags`, `variables.tf`, `main.tf`,
      `outputs.tf`, `terraform.tfvars.example` (placeholders only).
- [ ] State keys `autoscale-notify/dev/terraform.tfstate`,
      `autoscale-notify/prod/terraform.tfstate`; `use_lockfile = true`.
- [ ] IAM least-privilege inline policies per §7 of `docs/architecture.md`, with
      comments next to unavoidable `Resource: "*"` (tagging/EC2/ASG describe) and
      conditions.
- [ ] Queue policies (EventBridge rule ARN + SNS topic ARN conditions), SNS topic
      policies (service principals, source account/ARN conditions), Lambda
      resource policy for async dispatcher invoke, EventBridge rules with
      configurable filters, 3 queues + 3 DLQs, 4 topics, 7 ops alarms, 4 log
      groups (14-day retention).
- [ ] `terraform fmt -check -recursive`, `terraform -chdir=... init -backend=false`,
      `terraform validate` in both env roots.

**Exit criteria:** fmt/validate pass; TFLint and Checkov run in CI (and locally if
installed) with no unresolved high/critical findings or documented suppressions;
plan-only review of resource inventory.

### Stage 4 — Cost and optional modules, policy review

Work items:

- [ ] `modules/budgets`: monthly cost budget, limit default USD 5 (variable,
      validation > 0), `ACTUAL` and `FORECASTED` notifications at 50%/80%/100%
      with `GREATER_THAN`, SNS topic ARN target; `enable_budget` flag (prod default
      true, dev default false — confirm with owner); no budget actions.
- [ ] `modules/cost-anomaly`: adopt existing monitor ARN (variable) or create a
      dimensional `SERVICE` monitor; immediate subscription to
      `cost-anomaly-anchor` SNS topic; threshold variable (planned default total
      impact > USD 1); `enable_cost_anomaly_detection` flag (prod true, dev false —
      confirm); document new-monitor 24h delay and Cost Explorer prerequisite.
- [ ] `modules/dynamodb`: optional on-demand idempotency table, TTL attribute,
      encryption, deletion protection off (configurable), `enable_idempotency`.
- [ ] Optional workload health alarms (off by default; count/config validated and
      cost note shown). Workload alarms must use the `autoscale-notify-<env>-app-`
      prefix so the `alarm-state-change` rule ingests them; ops alarms use
      `autoscale-notify-<env>-ops-` and notify `ops-alerts` directly. SMS enable
      flag attaches direct-SMS publish permission and is off by default.
- [ ] `docs/architecture.md` and `docs/cost-estimation.md` updated if final alarm
      counts, resource names or defaults differ from Stage 0 (keep §8.5 inventory
      and cost lines exact).
- [ ] `terraform fmt/validate` + Checkov/TFLint; review every IAM policy and
      resource policy against §7.

**Exit criteria:** all modules and env roots validate; fmt-check clean; policy
review documented; cost estimate checked against final inventory.

### Stage 5 — CI/CD, scripts and security workflows

Work items:

- [ ] `.github/workflows/ci.yml`: on push/PR; install Python 3.12 with `uv`,
      `uv sync --frozen`, `uv run ruff check .`, `uv run ruff format --check .`,
      `uv run pytest` (unit/contract only, no network), coverage report; minimal
      `permissions: contents: read`; pinned action SHA versions.
- [ ] `.github/workflows/terraform-check.yml`: `terraform fmt -check -recursive`,
      `init -backend=false`, `validate` for bootstrap/dev/prod, TFLint, Checkov;
      no AWS credentials; minimal permissions.
- [ ] `.github/workflows/security-scan.yml`: `pip-audit` (via uv/requirements),
      dependency review where supported, Checkov IaC scan (and any secret scan);
      least privilege; pinned actions; schedule + PR/push triggers.
- [ ] `.github/workflows/deploy.yml`: `workflow_dispatch` (and/or protected
      branch) with inputs validated (`environment`, `action=plan|apply`,
      `confirm_apply`), GitHub OIDC (`id-token: write` only in the job that needs
      it), separate dev/prod deploy roles and GitHub Environments, plan → upload
      plan artifact → human review/approval → apply exact saved plan; **prod job
      requires prod Environment reviewers**; no auto-destroy; no static AWS keys;
      never applies from ordinary PRs or pushes without the approval path.
- [ ] Scripts (owned by Stage 5, finalized in Stage 8):
      `scripts/check_prerequisites.py` (read-only tool/identity/region/tool
      checks), `scripts/deploy.py` (guarded wrapper that shows the 8-point approval
      checklist and refuses to apply without explicit confirmation flag),
      `scripts/verify_deployment.py` (read-only checks, no notifications),
      `scripts/destroy.py` (never auto-runs; shows exact env/resources/data loss
      and requires explicit approval flag + confirmation), plus `build_lambda.py`
      from Stage 2.
- [ ] Confirm whether deploy workflow belongs in this repo/subfolder and whether
      the Git repo is standalone (owner decision).

**Exit criteria:** workflows pass actionlint/YAML validation and run without AWS
credentials in PR mode; any deploy job requires explicit environment approval;
scripts have `--help` and dry-run behavior, tested with mocks/unit tests.

### Stage 6 — Bootstrap and dev deployment (approval gated)

**No step here runs without explicit owner approval displayed with the 8-point
checklist.**

1. **Preflight (read-only):** `sts get-caller-identity`, verify account
   `602423288906` and explicit `ap-south-1`; check caller permissions for needed
   services (S3, IAM, Lambda, SQS, SNS, EventBridge, CloudWatch, Logs, Budgets,
   CE/CAD, SSM, DynamoDB if enabled); verify CloudTrail management logging and
   Cost Explorer status; list existing anomaly monitors; list existing Lambda
   functions/roles/queues/topics with project prefix for collisions; confirm
   recipient emails and (optional) whether Slack/Teams will be configured.
2. **Bootstrap approval + apply:** show checklist (operation: create state bucket
   and optional OIDC roles; env: account bootstrap; account/region; resources;
   cost; risks; rollback — leaving bucket/OIDC in place or separately approved
   removal). Apply reviewed bootstrap plan.
3. **Dev plan:** `init` with dev backend, review plan; show checklist (resources,
   estimated cost ~$1.33/month without free tier, risks, rollback = revert code
   and apply once approved). **STOP for explicit approval.**
4. **Dev apply:** apply the exact saved plan only after approval; capture outputs.
5. **Secrets & subscriptions:** operator sets SSM SecureString values
   (`aws ssm put-parameter --overwrite`) for Slack/Teams/SMS only if used;
   recipients confirm SNS email subscription emails; verify confirmed status via
   read-only check (never print email addresses in logs).
6. **Verification:** run `verify_deployment.py` (read-only) covering functions,
   queues/DLQs, mappings with `ReportBatchItemFailures`, rules/targets, topic
   policies, alarms, log retention, budget/CAD config, no SMS enabled. Then, only
   with separate approval, run an owner-approved end-to-end smoke test: publish a
   synthetic EventBridge test event to a test bus? (do not pollute real monitored
   resources) or use `events:PutEvents` with a synthetic `aws.autoscaling`-shaped
   event and observe logs/DLQ; capture the real Budgets SNS sample if feasible
   without triggering real notifications, and verify CAD delivery. **Real
   external notifications require explicit approval and the checklist.**
7. Record observed costs and verification output in the evidence log; update
   `docs/event-schemas.md` fixtures if real samples differ.

### Stage 7 — Production readiness and deployment (separate approval)

- [ ] Prod plan using prod backend key and prod variables (budget/CAD enabled per
      owner decision; dev account-level cost controls disabled if both envs run).
- [ ] Review resource inventory, IAM diff, cost estimate (~$1.33/month default
      prod + prod-owned Budgets/CAD = free).
- [ ] Show 8-point approval checklist for prod apply; **STOP**; apply only with
      explicit prod approval (human reviewer on prod GitHub Environment if using
      CI).
- [ ] Configure prod recipients/webhooks and confirm email subscriptions.
- [ ] Verify prod read-only; record evidence. Prod deployment is optional until
      explicitly requested; dev-only deployment is a valid end state.

### Stage 8 — Hardening, runbooks and parity

- [ ] Security review: IAM policies, resource policies, KMS/encryption, S3 state
      bucket settings, SSM parameter handling, logs redaction tests, webhook URL
      allowlists, dependency audit, Checkov/TFLint findings, action pinning.
- [ ] Operational runbooks: `docs/runbooks/` (or sections in docs) for DLQ
      investigation, dispatcher failure, secret rotation (SSM overwrite),
      email subscription confirmation, budget/CAD alerts, adding an alarm,
      disabling a channel, role/permission troubleshooting, state recovery
      (S3 versioning), state lock recovery (`force-unlock` under approval).
- [ ] Verify local-vs-CI commands: install/use `uv`, `ruff`, `tflint`, `checkov`
      locally where possible or document CI-only steps; confirm `AGENTS.md`
      commands match actual tooling.
- [ ] Unit test coverage review; add missing edge cases (empty batches, malformed
      bodies, partial failures, throttling, 429 `Retry-After`, SSM missing
      parameter, Teams/Slack failure isolation, SMS disabled, dedupe disabled and
      enabled, enrichment AccessDenied).
- [ ] Ensure all optional features remain off by default and defaults in code,
      Terraform and docs agree.

### Stage 9 — Documentation, README rewrite and pre-publish checklist

- [ ] Rewrite `README.md` from scratch: accurate overview, architecture diagram,
      supported events, deployment/verification/teardown steps, configuration,
      cost estimate, security model, limitations. Remove stale CloudFormation/RDS
      claims. No fabricated screenshots, badges, test results, coverage, or cost
      observations — only observed outputs with date/environment noted.
- [ ] Finalize docs cross-references (`architecture.md`, `event-schemas.md`,
      `cost-estimation.md`, `implementation-plan.md`, module READMEs, skill).
- [ ] Complete the pre-publish checklist (§9 below).
- [ ] Commit/push/publish only with explicit approval; repository layout decision
      resolved first.

## 5. Testing strategy

| Layer | Location | Tools | Network? |
| --- | --- | --- | --- |
| Unit | `tests/unit/` | Pytest, fakes for AWS clients/HTTP/clock/sleep | No |
| Contract | `tests/contract/` | JSON fixtures under `tests/fixtures/` exercised through normalizer/router | No |
| Moto | `tests/unit/` or `tests/contract/` | Moto for SQS/SNS/DynamoDB/SSM/Lambda contexts | No |
| Integration (opt-in) | `tests/integration/` | Real AWS, only with `RUN_AWS_INTEGRATION_TESTS=1` and owner approval | Yes, gated |

- No test sends real email, SMS, Slack or Teams messages. SNS/Slack/Teams
  providers use fake transports or Moto.
- Coverage target: at least 90% line coverage for `services/`, `providers/`,
  `utils/`; report overall coverage honestly.
- CI runs Python 3.12 (target runtime). Local Python 3.13 may run tests if
  compatible, but 3.12 CI is authoritative; avoid 3.13-only syntax.
- Integration tests must be skipped by default (`pytest -m integration` opt-in).

## 6. Deployment lifecycle (detailed)

### 6.1 Preflight (read-only)

Commands (from repo root; every AWS call passes `--region ap-south-1` explicitly
or uses a reviewed script that does):

```powershell
aws sts get-caller-identity
aws configure list
terraform version
aws --region ap-south-1 cloudtrail get-trail-status --name <trail-if-any>   # or describe-trails
aws --region ap-south-1 ce get-anomaly-monitors
aws --region ap-south-1 budgets describe-budgets --account-id 602423288906
```

Confirm: account ID matches intended target; region is `ap-south-1` (or explicitly
chosen); permissions; existing resources/name collisions; CloudTrail logging;
Cost Explorer enabled; CAD monitors; recipients available. No write calls.

### 6.2 Bootstrap (account-level, separate root)

1. Review `terraform/bootstrap` configuration and plan locally (local bootstrap
   state; do not commit state).
2. Present 8-point approval checklist:
   - **Operation:** create Terraform state S3 bucket and (if approved) GitHub OIDC
     provider + dev/prod deploy roles.
   - **Environment:** account-level bootstrap (shared by dev/prod).
   - **AWS account/region:** `602423288906` / `ap-south-1` (OIDC provider is
     global IAM).
   - **Resources affected:** S3 bucket `autoscale-notify-tfstate-<account>` with
     versioning/SSE-S3/BPA/TLS-only policy/lifecycle; optional OIDC roles.
   - **Estimated cost:** < $0.01/month S3 (bucket has no fixed monthly fee; state
     tiny); IAM free.
   - **Risks:** state bucket deletion/data loss of Terraform state; misconfigured
     bucket policy; OIDC trust policy too broad (mitigate repo/branch/environment
     conditions and protected environments); bootstrap state stored locally must
     be kept safe.
   - **Rollback/cleanup:** remove optional OIDC roles/provider first; state bucket
     can be emptied/deleted only after all environment states are no longer
     needed and with separate approval; S3 versioning allows previous state
     recovery.
3. Apply only after explicit approval; verify bucket controls read-only.

### 6.3 Environment plan → approval → apply (repeat per env)

1. Provide `backend.hcl` (gitignored) from `backend.hcl.example`; initialize:
   `terraform -chdir=terraform/environments/<env> init -backend-config=backend.hcl`.
2. Build Lambda zip(s) first; run `terraform plan -out=<env>.tfplan` and inspect
   the saved plan. Never apply an unreviewed or stale plan; if code/config changed
   after planning, re-plan.
3. Present the 8-point checklist (operation, env `dev`/`prod`, account/region,
   resource inventory, cost from `docs/cost-estimation.md` with delta, risks,
   rollback = revert code and apply reviewed plan or approved destroy, data-loss
   notes).
4. **STOP.** Apply the exact saved plan only with explicit owner approval.
5. Verify with `scripts/verify_deployment.py` (read-only). Configure secrets via
   operator SSM calls, confirm SNS email subscriptions.

### 6.4 CI/CD flow (GitHub Actions with OIDC)

- Pull requests: validation only (`ci.yml`, `terraform-check.yml`,
  `security-scan.yml`), `contents: read`, no AWS credentials.
- Deploy: manual `workflow_dispatch` with validated inputs; job assumes the
  environment-specific role via OIDC (no static keys); runs plan and stores the
  plan artifact; **separate approved job** (GitHub Environment protection with
  required reviewers; prod reviewers mandatory) applies the exact saved plan.
  Prod is never applied from an ordinary PR/push; never auto-destroy.
- Workflow permissions minimized per job; actions pinned to full commit SHAs.

### 6.5 Rollback

- Code/config regression: revert the change, re-plan, show checklist, apply the
  reviewed plan under approval.
- Failed apply: inspect Terraform error/state; do not hand-edit state; use
  `terraform state` read-only or re-run plan; fix and apply under approval.
- State corruption: restore a previous object version from the versioned S3
  bucket (owner approval required for state writes/recovery steps).
- Notification issues: disable a channel via SSM/env configuration change +
  approved apply; secrets can be rotated by operator via SSM overwrite without
  Terraform apply (values ignored by lifecycle).

### 6.6 Destroy / cleanup (never automatic)

1. Show exact environment, account/region, resources to be deleted, data loss
   (queues/DLQ messages, DynamoDB table if enabled, logs, SSM parameters, budget/
   CAD resources if owned by env), cost after cleanup, and that the S3 state bucket
   is preserved unless separately approved.
2. Present 8-point checklist and **STOP** for explicit approval.
3. Run `terraform destroy` only for the approved environment; never for both or
   bootstrap in the same approval.
4. Verify resources are gone (read-only); remove local plan files/state artifacts
   as appropriate. Delete the state bucket only with a separate explicit approval
   after all environment states are no longer needed.

## 7. Approval gates (hard stops)

Use the full template in
`.opencode/skills/aws-terraform-engineering/references/approval-gate-checklist.md`
(operation, environment, AWS account and region, resources affected, estimated
cost implications, risks, rollback/cleanup). Mandatory approval before:

- `terraform apply` (bootstrap/dev/prod), `terraform destroy`/resource removal;
- any production deployment or prod plan apply;
- any AWS API call creating/modifying chargeable infrastructure;
- enabling SMS or any optional paid capability (DynamoDB, workload alarms, Slack/
  Teams if they imply paid plan changes outside AWS, demo infrastructure);
- sending any real external notification (email/Slack/Teams/SMS);
- `git push`, publishing the GitHub repo, or making it public.

Local coding, linting, formatting, tests with mocks/Moto, `terraform fmt`,
`init -backend=false`, `validate` are allowed without approval. A general
"build the project" instruction is not approval for any gate.

## 8. Open decisions and risks log

Update this table as decisions are made/observed. Owner input needed for items
marked **question**.

| ID | Item | Status / needed decision | Impact if unresolved |
| --- | --- | --- | --- |
| O1 | Repository layout: standalone repo vs subfolder `AutoScale-Notify/` of `project-showcase` | **Question** — owner must decide before commits/push/CI/OIDC | OIDC trust policy repo/subject and publish steps differ; CI workflow paths differ |
| O2 | Local Python 3.13.2 vs target 3.12 | Proposed: keep target 3.12, CI tests 3.12, local tests run with 3.12 via `uv` or compatible 3.13 | Local/CI behavior drift if 3.13 runs differently; avoid 3.13-only syntax |
| O3 | Local region `us-east-1` vs design `ap-south-1` | Proposed: explicit `ap-south-1` for all project AWS calls; local profile unchanged | Wrong-region resources or "missing" resources during verification |
| O4 | Local tools missing (`uv`, `ruff`, `tflint`, `checkov`, `make`) | **Question** — install locally or accept CI as source of truth | Local verification gaps; `AGENTS.md` commands need `uv` |
| O5 | Email format: SNS email is plain text; templates are HTML rendered→plain text | Proposed: keep one HTML template set + plain-text conversion; Slack/Teams use structured JSON | Emails look plainer than HTML-branded mail; alternative is adding SES (not approved/planned) |
| O6 | Budgets notification JSON exact schema | Open — verify with approved live sample; normalizer defensive; missing values never fabricated | Contract fixture may need adjustment after live verification |
| O7 | CAD monitor ownership and EventBridge delivery | Proposed: adopt existing monitor if present else create one; IMMEDIATE subscription + subscription-less anchor topic + EventBridge rule; verify live; fallback SNS→SQS with dedupe | Default AWS monitor/daily email may already exist; duplicate/absent events if wiring differs |
| O8 | Account-wide cost controls in single account | Proposed: prod owns Budgets/CAD; dev disables them by default; ASG/EC2/CloudTrail rules narrowed or disabled in dev when both envs run | Duplicate account-wide alerts if both environments active |
| O9 | Default alarm list/count (currently 7 ops alarms: 3 DLQ + 4 Lambda Errors) | **Question** — confirm this set; workload health alarms remain opt-in (`$0.10/alarm-month`) | Cost line and verified inventory depend on final count |
| O10 | Default CloudTrail API rule and EC2 state-change rule enabled by default | Proposed: yes, with allowlist/states filter; requires CloudTrail management logging for API events | If CloudTrail not enabled, API rule silently receives nothing; extra event volume in shared account |
| O11 | GitHub OIDC bootstrap roles in this repo vs account admin setup | **Question** — owner/account admin must confirm ability to create OIDC provider/roles; bootstrap apply requires approval | CI/CD deploy cannot assume roles until set up; local applies remain possible under approval |
| O12 | Channel defaults and recipients | Proposed: email enabled at WARNING; Slack/Teams disabled at WARNING until owner supplies SSM values; SMS disabled at CRITICAL; recipients/emails pending owner | INFO events not emailed by default; confirm preference |
| O13 | Dispatcher async failure replay | Proposed: no async DLQ by default; dispatcher `Errors` alarm + logs; revisit if replay required | A failed async dispatch after Lambda retries is not auto-replayed; visibility via alarm/log |
| O14 | Partial channel failure semantics | Proposed: isolate channels in dispatcher; if some succeed and others fail, log failed channel without retrying whole alert; if all fail, raise | A failed channel may not get automatic retry for that alert unless revisited |
| O15 | Budget/CAD delays and no hard cap | Accepted limitation; document in README | Costs can exceed USD 5 before notifications; no automatic stop |
| O16 | SMS enablement and India DLT/TRAI prerequisites | Disabled by default; requires separate approval, cost lookup, sandbox exit and registrations | SMS cannot be enabled without owner action; excluded from estimate |
| O17 | Teams Workflows URL host allowlist/success codes | Open — verify current Microsoft docs in Stage 2; configurable allowlist | Webhook validation may need tightening before prod |
| O18 | Deploy permissions for IAM user `terrafoem` | Not verified (IAM/pricing listing denied); owner/account admin must confirm deploy role/user | Bootstrap/apply may fail with AccessDenied; do not alter IAM |
| O19 | Whether to create a CloudTrail trail/S3 log bucket | Not created by default; requires separate cost/security decision | Needed only if account has no CloudTrail management logging; adds S3 cost/attack surface |
| O20 | Budgets SNS topic encryption | Plain topic by design (Budgets requires extra KMS permissions; CMK costs $1/mo) | If account policy requires KMS for SNS, cost/complexity increases and needs owner decision |

## 9. Pre-publish checklist (Stage 9, before any push/publication)

- [ ] Owner resolved repository layout (O1) and approved `git push`/publication.
- [ ] `AGENTS.md` and docs match implementation and actual commands.
- [ ] No secrets, real emails, phone numbers, webhook URLs, account IDs beyond
      non-sensitive placeholders, tfstate, tfplan, `.terraform/`, `backend.hcl`,
      `.env`, or build artifacts staged.
- [ ] `git status` / `git diff` reviewed; stale README claims removed.
- [ ] No fabricated screenshots, badges, outputs, benchmark numbers, deployment
      claims or cost observations; any results shown are real and dated.
- [ ] CI/security workflows pass; pinned actions; least-privilege permissions.
- [ ] `docs/implementation-plan.md` checkboxes, evidence log and decisions/risks
      updated with only observed results.
- [ ] License/ownership checked with owner if making the repo public.
- [ ] Explicit approval obtained before push/publication; never push to
      `project-showcase` `main` without owner approval.

## 10. Version upgrade procedure

1. Read release notes/changelogs for Terraform, AWS provider, Python runtime,
   Jinja2, actions, boto3 (runtime) and tooling.
2. Update pins in one PR: Terraform/provider (`versions.tf` + committed lock
   files for all supported platforms), Python version files, `uv.lock`, pinned
   GitHub Actions SHAs, dependency manifests.
3. Run full local/CI validation: Ruff, Pytest, `pip-audit`, `terraform fmt -check`,
   `init -backend=false`, `validate`, TFLint, Checkov, and any contract tests.
4. For Terraform/provider upgrades, generate a plan (no apply) for dev; review
   for resource replacement/destroy; update docs and cost estimate if resource
   behavior/pricing changes.
5. Apply upgrades only through the normal approval gates (dev, then prod
   separately); verify and record evidence. Never upgrade production silently.
6. Keep `use_lockfile = true`; do not reintroduce a DynamoDB lock table. Never
   introduce a KMS CMK, EC2/RDS/VPC/NAT or other fixed-cost resource without a
   cost estimate, ADR and explicit approval.

## 11. Owner questions carried forward (non-blocking for Stage 1 code)

1. Repository: should `AutoScale-Notify` become its own GitHub repository, or
   stay a subfolder of `project-showcase` (and if subfolder, where should CI
   workflows live)?
2. Confirm account `602423288906` and region `ap-south-1` are the intended
   deployment target, and who can grant/verify deploy permissions for bootstrap
   and applies.
3. Confirm the defaults: email at `WARNING` (INFO logged only), Slack/Teams
   disabled until configured, SMS disabled, DynamoDB idempotency disabled, 7 ops
   alarms, 14-day log retention, prod-owned Budgets/CAD, dev cost controls off.
4. Confirm CloudTrail API rule and EC2 state-change rule should be enabled by
   default (with filters), and whether the account has CloudTrail management
   logging and Cost Explorer enabled.
5. Choose notification recipients/ops email (and whether Slack/Teams will be
   used); do not paste real webhooks into chat — they will be set via SSM later.
6. Do you want local installation of `uv`, `ruff`, `tflint`, `checkov` (and
   Python 3.12 via `uv`), or should CI be the source of truth?
7. Accept the plain-text SNS email rendering of HTML templates, or do you want a
   different email approach (e.g., SES HTML — additional cost/complexity,
   separate approval)?
8. For CAD: should the project adopt an existing monitor if one exists, or create
   a dedicated monitor? (A read-only preflight can check first.)
9. GitHub OIDC: who will create/approve the OIDC provider and dev/prod deploy
   roles, and which GitHub Environments/reviewers should protect prod?

## 12. Progress checklist / evidence log

| Stage | Status | Date | Evidence |
| --- | --- | --- | --- |
| 0 | Complete — approved | 2026-12-23 | Stage 0 docs created; tooling/identity/research recorded §2; owner replied "YES PROCEED" |
| 1 | Complete — awaiting review | 2026-12-23 | `uv sync --frozen` (uv 0.14.0, Python 3.12.16, 53 packages); `uv run --frozen ruff check .` → All checks passed; `uv run --frozen ruff format --check .` → 29 files already formatted; `uv run --frozen pytest -q` → 204 passed; `pytest --cov` → 98.54% (fail_under 90); `uv run --frozen pip-audit` → No known vulnerabilities found (local package skipped). Files: `pyproject.toml`, `uv.lock`, `.gitignore`, `.python-version`, `src/autoscale_notify/**`, `tests/{unit,contract,fixtures}/**`. No network/AWS calls, no Terraform/CI, no git commit/push. |
| 2 | Not started | — | — |
| 3 | Not started | — | — |
| 4 | Not started | — | — |
| 5 | Not started | — | — |
| 6 | Not started | — | — |
| 7 | Not started | — | — |
| 8 | Not started | — | — |
| 9 | Not started | — | — |

When updating, paste actual command output excerpts or links to CI runs (not
paraphrased claims) and date them.
