# Setting Up a Playground for a Team

Connect the playground to an identity provider: people then sign in, and only do what their role allows.
Any provider that supports OpenID Connect should do. It was tried with [Keycloak](https://www.keycloak.org).

## Who Can Do What

In a workspace, someone has one of four roles:

| Role | What they can do |
|---|---|
| **Caller** | call the flows that [are APIs](schedules-and-apis.md#calling-a-flow-from-a-program), and see nothing else. It's meant for programs |
| **Viewer** | also look at the flows, their runs and the connections |
| **Operator** | also run, stop and schedule the flows, as they were last saved, and make them APIs |
| **Admin** | also change the flows and the connections, and run a change without saving it |

These roles come from several places, and the highest one counts:

* **Members**: in the settings of a workspace, an admin of the playground chooses who has which role there.
* **The playground itself** has the same roles. Except for admin, they only count in *Default*. An admin of the playground can do everything, in all workspaces. Only these admins create and delete workspaces, choose their members, give others their roles and change the [run limits](flows.md#following-your-flows).
* **The demo**: everyone who signs in is an operator of *Demo*, *Open data* and *Agents*, even without any other role. Once *Agents* has a model, they can all run flows that use it. To keep strangers out, start the playground with `PLAYGROUND_DEMO=false`, or let the provider choose who can sign in.

Without a role anywhere, someone who signs in sees nothing, until an admin gives them one.

![The members of a workspace](../images/playground/members.webp)

You can only add people who have already signed in once. A change applies right away.

## Users

The roles of the playground itself come from [the identity provider or the configuration](#setting-up-the-login). An admin can also give one in *Users*, in the menu with their name:

![Everyone who signed in, with their roles](../images/playground/users.webp)

A role with a lock comes from the sign-in, and can only be changed there. You can't change your own role: ask another admin.

## API Keys

A script can't sign in. Give it an API key, which you create in *API keys*, in the menu with your name:

![A new API key, and how to use it](../images/playground/keys.webp)

Send it in the header `X-API-Key`. For example, this runs the last saved version of a flow. Its id is in the address of its page:

```
curl -H "X-API-Key: $KEY" -H "Content-Type: application/json" -d '{ "inputs": { "day": "2026-12-28" } }' \
  https://flows.example.com/api/flows/2ef6456c-1932-4149-9917-67ab6e8a214a/activations
```

A key acts as you, within the limits that you choose: what it can do, in which workspace, and for how long. If you lose a role, your keys lose it too.
It can't use the assistant, create other keys, or do what only an admin of the playground can.

The playground only keeps a fingerprint of each key: if you lose one, create another. Admins can see and remove the keys of everyone.

> 🚨 A role that comes from the provider is checked when someone signs in. When someone leaves the team, also remove their keys: until they expire, they keep the role from the last visit.

## Setting Up the Login

At the provider, create a client with a secret. Allow it to redirect to `/auth/callback` after signing in, and to `/logout` after signing out, as in `https://flows.example.com/auth/callback`.

Then describe it in `playground/config/application.yaml`, and restart the playground:

```yaml
playground:
  login:
    enabled: true
    server: https://id.example.com/realms/team
    client: playground
    roles:
      admin: flow-admins, ada@example.com
      operator: on-call
      viewer: "*"
```

Give the secret of the client in the environment variable `PLAYGROUND_LOGIN_SECRET`.

People stay signed in for as long as the provider allows, and for up to a day without using the playground.
Their theme, how many rows their tables show and the tool of the example requests follow them to any browser. Unsaved changes to a flow stay in the browser where they were made. If several people sign in there, each only sees their own.

Each role takes one or several of these, separated by commas:

* the name of a role or a group, which the provider gives in the claim `groups`
* an email. It only counts if the provider has verified it (`email_verified`)
* `*`, for everyone who can sign in

If the provider has its roles in another claim, name it in both `quarkus.oidc.roles.role-claim-path` and `quarkus.oidc.agents.roles.role-claim-path`.

[On Kubernetes](../kubernetes/README.md), the Pulumi package takes care of what follows.

To make the playground available on the network, put it behind a reverse proxy that handles HTTPS, and set these variables:

| Variable | Why |
|---|---|
| `PLAYGROUND_HOSTS=localhost,127.0.0.1,flows.example.com` | requests to any other name are refused. Keep the first two: the assistant uses them |
| `QUARKUS_HTTP_PROXY_PROXY_ADDRESS_FORWARDING=true` | the playground can then tell that people reach it over HTTPS, from the header `X-Forwarded-Proto` |
| `QUARKUS_HTTP_HOST=0.0.0.0` | only if the proxy is on another server. The port 8190 must then be closed to everyone else. Without a login, whoever reaches it is an admin, and the log warns about it at each start |

> 🚨 Only make someone an admin of a workspace if you trust them with the server. Their flows can reach whatever it reaches, and use any of its secrets by name.
> Workspaces keep teams out of each other's way. They don't isolate their flows from each other.

Also note that:

* all workspaces can use the flows and the connections of *Default*
* everyone who was given a role can use the assistant, which is paid for by the account of the server. A viewer can, and so can a member of any workspace. Access to the demo alone isn't enough

## Trying It Locally

`compose.yaml` has a Keycloak, with a few people to sign in as:

```
docker compose --profile login up --wait
```

```yaml
playground:
  login:
    enabled: true
    server: http://localhost:8180/realms/playground
    secret: playground-login-for-this-machine
    roles: { admin: playground-admin, operator: playground-operator, viewer: playground-viewer }
```

Sign in as `ann` (an admin), `bob` (an operator), `cyd` (a viewer) or `dan`, who has no role and only sees the demo. Their password is `playground`.
