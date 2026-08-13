# diver_api

Core API (Kotlin · Ktor · Exposed · PostgreSQL) for organizations, apps and
deeplinks.

## Authorization

Every route requires a Keycloak access token. Verification is RS256 against the
realm JWKS plus `iss`/`exp`/`aud` — this service holds no Keycloak credentials
and shares no secret with `diver_auth`; both simply verify the same tokens.
See [KeycloakAuth.kt](src/main/kotlin/com/diver/auth/KeycloakAuth.kt).

**The organization is the only authorization boundary.** Apps and deeplinks
carry no membership of their own; they inherit scope by joining up through
`apps.organization_id`.

### The check lives on the route prefix

```kotlin
route("/organizations/{orgId}") {
    requireOrgMembership()   // once, for everything below
    getApps(); postApp(); getDeeplinks(); postImport() // …
}
```

[requireOrgMembership()](src/main/kotlin/com/diver/auth/OrgScope.kt) resolves the
org from `{orgId}` or `{orgSlug}`, confirms the caller's membership, and
publishes an `OrgContext` for the handlers. Mounting it on the group rather than
per-handler is deliberate: a route added inside the block inherits the check and
*cannot* forget it. The previous per-handler style had already drifted — deeplink
routes compared only `deeplink.appId` and never verified the app belonged to the
organization in the path.

Storage reinforces it: `getAppInOrg(appId, orgId)` and
`getDeeplinkInOrg(deeplinkId, appId, orgId)` require the organization, so an
unscoped cross-tenant read is not expressible.

### 404, not 403, for non-members

A 403 would confirm the organization exists, turning `by-slug` URLs into an
enumeration oracle. Non-members get 404 on every org-scoped route. 403 *is* used
once membership is established and only the role is insufficient — at that point
the caller already knows the org exists.

### Roles

| Role | Read | Write apps/deeplinks | Import | Manage org |
| --- | --- | --- | --- | --- |
| `OWNER` | ✅ | ✅ | ✅ | ✅ |
| `ADMIN` | ✅ | ✅ | ✅ | — |
| `MEMBER` | ✅ | ✅ | ✅ | — |
| `IMPORTER` | ✅ | — | ✅ | — |

Policy lives only in [Role](src/main/kotlin/com/diver/models/Membership.kt); routes
never compare role names themselves.

### Membership lifecycle

| Method | Path | Who |
| --- | --- | --- |
| `GET` | `/organizations/{orgId}/members` | any member |
| `PUT` | `/organizations/{orgId}/members/{subject}` | owner/admin, subject to seniority |
| `DELETE` | `/organizations/{orgId}/members/{subject}` | owner/admin, or yourself ("leave") |
| `GET` `POST` | `/organizations/{orgId}/invitations` | owner/admin |
| `DELETE` | `/organizations/{orgId}/invitations/{id}` | owner/admin |
| `GET` | `/invitations/{token}` | any signed-in user — preview |
| `POST` | `/invitations/{token}/accept` | the invited address |

**Invitations are keyed by email, not subject**, because the invitee usually has
no Keycloak account yet and therefore no `sub` to hang a membership on.
Accepting converts the invitation into a membership in one transaction.

Only the **SHA-256 hash** of the token is stored; the raw value exists solely in
the link. It's returned once, at creation — there's no mailer in this stack, so
the dashboard shows a copyable link instead. Invitations expire after 7 days, and
re-inviting the same address replaces the outstanding link rather than leaving
two live tokens.

Acceptance requires the caller's token email to match the invited address, so a
link pasted into a group chat can't be redeemed by the wrong person. Note the
realm currently has `verifyEmail: false` — **turn it on before relying on
email-derived membership**, or someone can register under an address they don't
own.

**Seniority.** `Role.outranks` is the single rule: owners may act on anyone,
everyone else must be strictly senior. So an admin can neither promote anyone to
admin/owner nor demote an owner, which is what stops an admin quietly becoming
one.

**Last-owner protection.** Demoting or removing the final owner is refused with
409. The owner count and the write share one transaction — a read-then-write lets
two concurrent demotions each see two owners and leave zero, orphaning the
organization permanently.

### Machine callers: API keys

CI authenticates with an org-scoped key, presented the same way as a user token:

```
Authorization: Bearer dk_…
```

The `dk_` prefix means the JWT provider simply fails to parse it and the API-key
provider picks it up. Both providers are registered on one `authenticate(...)`
block, so **two authentication mechanisms resolve to the same `OrgContext`** —
there is no second authorization path for machines, because two paths is how one
of them ends up wrong.

A key authenticates as `IMPORTER`: it can import routes and read the
organization, but cannot write deeplinks, view members, manage keys, or touch
the organization itself. Keys may optionally be scoped to a single app, in which
case any route naming a different app returns 404.

| Method | Path | Who |
| --- | --- | --- |
| `GET` `POST` | `/organizations/{orgId}/api-keys` | owner/admin |
| `DELETE` | `/organizations/{orgId}/api-keys/{keyId}` | owner/admin |

Only the SHA-256 hash is stored; the secret is shown once at creation. Revoking
is a soft delete, so `last_used_at` survives as an audit trail, and takes effect
on the next request. Mint keys in the dashboard under **Members → API keys**.

Routes that are about a *person* — `GET`/`POST /organizations` and invitation
redemption — live in their own `authenticate(TOKEN_AUTH)` block, so a key gets a
clean 401 rather than reaching code that assumes a human.

`POST /organizations/{orgId}/apps/{appId}/import` is the current shape and what
the builders now send. The old `POST /import` (org/app in the body) still works
with either credential — **but it now requires one, so any pipeline that hasn't
been given a key will 401.**

## https deeplinks and link files

An environment carries both ways of addressing a build, and the platform
identity behind them:

```json
{
  "name": "Production",
  "scheme": "acme",
  "linkDomain": "links.acme.com",
  "android": { "packageName": "com.acme.app", "sha256CertFingerprints": ["AA:BB:…"] },
  "ios": { "teamId": "ABCDE12345", "bundleId": "com.acme.app" }
}
```

`scheme` and `linkDomain` coexist rather than exclude each other: a custom
scheme always reaches the app but survives no mail client, while an https App
Link / Universal Link survives everything and reaches the app only once the
domain is verified. At least one of the two is required. The identities hang off
the **environment**, not the app, because flavors differ in exactly these fields
— `com.acme.app.dev` signed with a debug certificate is a different app to
Android than `com.acme.app`.

**The host moves between the two forms.** With a scheme, a template's `host` is
the URI authority (`acme://product/42`); over https the link domain is the
authority and the host becomes the first path segment
(`https://links.acme.com/product/42`). Route tables are written once, in the
scheme's shape, and the https shape is derived from it — including in the
generated `apple-app-site-association`, whose path patterns must agree with what
the dashboard actually launches.

Values are normalized on write (`Environment.normalized()`), so a fingerprint
pasted lowercase from `keytool` or a link domain pasted as a full URL is stored
in the form the verification files need. Malformed input is a 400, not a file
that fails verification silently months later.

| Method | Path | Returns |
| --- | --- | --- |
| `GET` | `/organizations/{orgId}/apps/{appId}/environments/{environment}/link-files` | Both verification files, rendered |

```json
{
  "environment": "Production",
  "linkDomain": "links.acme.com",
  "files": [
    {
      "platform": "android",
      "filename": "assetlinks.json",
      "path": "/.well-known/assetlinks.json",
      "url": "https://links.acme.com/.well-known/assetlinks.json",
      "contentType": "application/json",
      "content": "[\n  {\n    \"relation\": …"
    }
  ],
  "warnings": ["…"]
}
```

`content` is a string, not nested JSON: it is the artifact the user uploads, so
its whitespace and key order are part of it. **Diver generates these files but
does not host them** — both platforms fetch them from the link domain itself
over https with no redirects, so nothing else can stand in for it. `warnings`
carries the reasons a file is missing or would fail verification as configured
(no fingerprints, no link domain, no deeplinks to claim).

## Tests

```bash
docker compose up -d db && ./gradlew test
```

They run the **real** application — real routing, the real membership
interceptor, real SQL — against PostgreSQL. Only the JWKS fetch is stubbed, with
a locally generated keypair. That's deliberate: the behaviour under test *is* the
interaction between routing, the interceptor and the queries, so mocking any of
them would test the mocks.

| Suite | Covers |
| --- | --- |
| `AuthorizationMatrixTest` | Every org-scoped route is 404 for a non-member and 401 unauthenticated |
| `MembershipRulesTest` | Role seniority, last-owner protection, invitation binding and single use |
| `ApiKeyTest` | CI keys: what they can reach, app/org scoping, revocation |
| `LinkFilesTest` | The exact shape of assetlinks.json and apple-app-site-association |
| `EnvironmentTest` | Scheme, link domain, fingerprint and app-ID normalization |
| `HttpsDeeplinkTest` | Platform identity round-tripping through Postgres, and the link-files endpoint |

**`AuthorizationMatrixTest.orgScopedRoutes` is a list you must extend when you
add a route.** It's what turns "someone dropped the guard" from a silent data
leak into a failing build — verified by removing `requireOrgMembership()` and
watching all four tests go red.

The database comes from `TEST_DB_URL` (default
`jdbc:postgresql://localhost:5433/diver_test`, i.e. the compose `db` service),
with `TEST_DB_USER` / `TEST_DB_PASSWORD` alongside. In CI, point them at a
service container. Tables are truncated between tests, so ordering never matters.

> Testcontainers would remove the setup step, but it cannot negotiate with
> Docker 29.x — its client fails the `/info` handshake with HTTP 400. Worth
> revisiting when Testcontainers catches up.

## Configuration

| Var | Required | Description |
| --- | --- | --- |
| `PORT` | no (8080) | HTTP port. |
| `DB_URL` / `DB_USER` / `DB_PASSWORD` | yes | PostgreSQL connection. |
| `KEYCLOAK_ISSUER` | **yes** | Realm issuer; must equal the `iss` claim, i.e. the browser-facing URL. |
| `KEYCLOAK_JWKS_URL` | no | Override when the issuer host isn't resolvable in-container. |
| `KEYCLOAK_AUDIENCE` | no (`diver-api`) | Comma-separated; token `aud` must contain one. |
| `BOOTSTRAP_OWNER_SUBJECT` | migration | See below. |

## Migrating existing data

Organizations created before the membership table have no members — which, by
the rules above, makes them invisible to everyone. Set `BOOTSTRAP_OWNER_SUBJECT`
to a Keycloak `sub` and start the service once; it adopts every memberless
organization and is idempotent, so it's safe to leave set.

Find your subject with:

```bash
curl -s localhost:3201/me -H "Authorization: Bearer $TOKEN"
```
