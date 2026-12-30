# Contributing

Thank you for your interest in improving ride-sharing-bench!

## Licence of contributions

This project is licensed under the [EUPL-1.2](LICENSE). Every contribution is published
under the same licence.

## Contributor License Agreement (CLA)

Before we can accept your first contribution, we need a signed **Contributor License
Agreement**. You keep the copyright of your contribution; the CLA grants the maintainer
the right to use it in the project and to license it under other terms as well (for
example to offer the software to public transport operators under a separate licence),
alongside the EUPL. Without it, the project could not stay under one hand.

You will get the CLA with your first pull request. Contributions without a signed CLA
cannot be merged.

## How to contribute

- For larger changes, open an issue first, so we can agree on the approach.
- Every source file starts with the copyright and SPDX header used in the repository:
  ```
  // Copyright 2026 Dr. Juergen A. Reiss
  // SPDX-License-Identifier: EUPL-1.2
  ```
  (with the comment syntax of the file type).
- Include tests for new behaviour and keep the existing ones passing (see the README for
  the commands).
- Never commit secrets, credentials or addresses of your own network.
- In case you use AI to do the coding, please include the prompt(s) in prompts.md.
- A local development environment needs OSM tools and data to run locally. The public servers are simply too slow to be fun. I run the OSM tools in a local mini-PC. I know, this makes is more difficult - but also more fun.
