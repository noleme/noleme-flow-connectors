# Releasing the Playground

A GitHub release publishes the connectors to Maven Central, the image to Docker Hub and the Pulumi package to npm, all with the version of the tag.

Use a tag with three numbers, such as `v0.11.0`. The workflow [`playground-publish.yml`](/.github/workflows/playground-publish.yml) tests the playground and the package first, then publishes the image, then the package. It deploys nothing: that is up to the projects that use the package.

To try it first, publish a **prerelease**, such as `v0.11.0-rc.1`. It doesn't go to Maven Central, nor become `latest`: npm has it as `next`.

## The Accounts

**Docker Hub**

The secrets `DOCKERHUB_USERNAME` and `DOCKERHUB_TOKEN` of the GitHub repository are a Docker ID that can write in `noleme/flow-playground`, and its access token. The token can read, write and delete: updating the page of the repository needs it.

> 🚨 Once `noleme` is converted to an organization, nobody can log in as `noleme` and its tokens stop working. Before the next release, replace both secrets with the Docker ID of an owner of the organization, and a token of theirs.

**npm**

There is no token: the package `@noleme/flow-playground-pulumi` has a trusted publisher, set in its settings on npmjs.com. It is GitHub Actions, with the organization `noleme`, the repository `noleme-flow-connectors`, the workflow `playground-publish.yml`, no environment, and `npm publish` allowed.

If the workflow or the repository is renamed, delete the trusted publisher and add a new one, then publish a release or a prerelease **within 2 days**: npm forgets a trusted publisher that wasn't used by then. When a value is wrong, `npm publish` fails with `ENEEDAUTH`.
