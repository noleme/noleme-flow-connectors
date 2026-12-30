# Releasing the Playground

A GitHub release publishes the connectors to Maven Central, the image to Docker Hub and the Pulumi package to npm, all with the version of the tag.

Use a tag with three numbers, such as `v0.11.0`. The workflow [`playground-publish.yml`](/.github/workflows/playground-publish.yml) tests the playground and the package first, then publishes the image, then the package. It deploys nothing: that is up to the projects that use the package.

To try it first, publish a **prerelease**, such as `v0.11.0-rc.1`. It doesn't go to Maven Central, nor become `latest`: npm has it as `next`.

## Setting It Up

This is only needed once.

**Docker Hub**

1. Create the organization `noleme`, and the public repository `flow-playground`.
2. Create an access token that can read, write and delete there: updating the page of the repository needs it.
3. In the settings of the GitHub repository, add the secrets `DOCKERHUB_USERNAME` and `DOCKERHUB_TOKEN`.

**npm**

1. Create the organization `noleme`.
2. npm can only trust a workflow for a package that exists, so the first version needs a token. On npmjs.com, create a granular access token that expires in a few days, with *Bypass two-factor authentication*, and *Read and write (publish and stage)* on the scope `@noleme`.
3. In the settings of the GitHub repository, add it as the secret `NPM_TOKEN`.
4. Publish a prerelease.
5. In the settings of the package on npmjs.com, add a trusted publisher: GitHub Actions, `noleme/noleme-flow-connectors`, the workflow `playground-publish.yml`, and allow `npm publish`.
6. Delete the secret `NPM_TOKEN`, and the token on npmjs.com.
7. Publish another prerelease or a release **within 2 days**: npm forgets a trusted publisher that wasn't used by then.
