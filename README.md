# Code coverage model

[![Join the chat at Gitter/Matrix](https://badges.gitter.im/jenkinsci/code-coverage-api-plugin.svg)](https://gitter.im/jenkinsci/code-coverage-api-plugin?utm_source=badge&utm_medium=badge&utm_campaign=pr-badge)
[![CI on all platforms](https://github.com/jenkinsci/coverage-model/workflows/GitHub%20CI/badge.svg)](https://github.com/jenkinsci/coverage-model/actions/workflows/ci.yml)
[![CodeQL](https://github.com/jenkinsci/coverage-model/workflows/CodeQL/badge.svg)](https://github.com/jenkinsci/coverage-model/actions/workflows/codeql.yml)
[![Line Coverage](https://raw.githubusercontent.com/jenkinsci/coverage-model/main/badges/line-coverage.svg)](https://github.com/jenkinsci/coverage-model/actions/workflows/quality-monitor-comment.yml)
[![Branch Coverage](https://raw.githubusercontent.com/jenkinsci/coverage-model/main/badges/branch-coverage.svg)](https://github.com/jenkinsci/coverage-model/actions/workflows/quality-monitor-comment.yml)
[![Mutation Coverage](https://raw.githubusercontent.com/jenkinsci/coverage-model/main/badges/mutation-coverage.svg)](https://github.com/jenkinsci/coverage-model/actions/workflows/quality-monitor-comment.yml)

This library Provides a Java API to parse and collect code coverage results.
It is used by my [Jenkins' coverage plug-in](https://github.com/jenkinsci/coverage-plugin) to visualize
the coverage of individual builds.

![Jenkins Coverage Plug-in Overview](doc/jenkins-1.png)
![Jenkins Coverage Plug-in Files](doc/jenkins-2.png)

Additionally, this library is used by my additional [Quality Monitor GitHub Action](https://github.com/uhafner/quality-monitor), that monitors the quality of projects based on a configurable set of metrics and gives feedback on pull requests (or single commits) in GitHub.
There are also two additional actions available to autograde student software projects based
on these metrics: [GitHub Autograding action](https://github.com/uhafner/autograding-github-action) and [GitLab Autograding action](https://github.com/uhafner/autograding-gitlab-action).

![Quality Monitor GitHub Action](doc/quality-monitor.png)

This library consists basically of two separate parts.
The first part is the model to manage several metrics in a hierarchical software project.
Metrics can be attached to modules, packages, files, classes, or methods.
The values can be aggregated or merged so that it is possible to zoom into every detail level.
For each node of the tree, the value of a metric can be computed using one of the following aggregations:

- `OVERALL` (default): the value of the whole subtree, e.g., the line coverage of all lines, the sum of the
  cyclomatic complexity of all methods, or the mean value of percentages like the class cohesion.
- `MAXIMUM` and `MINIMUM`: the largest or smallest value of the elements that provide the metric, e.g., the method
  with the highest cyclomatic complexity or the file with the worst line coverage. These elements are the methods for
  method metrics, the files for coverage metrics, and the classes for all other metrics.
  If a parser reports a metric on a coarser level only (e.g., the complexity of files), then these values are used.

The aggregated values of two trees can be compared as well, e.g., to compute the change of the maximum
cyclomatic complexity with respect to a reference build.

Supported metrics are code coverage (line, branch, instruction), mutation coverage (mutation killed rate, test strength), tests (number of tests), general software metrics (lines of code, non-commenting source statements, cyclomatic complexity, cognitive complexity, NPath-complexity, and class cohesion), and architecture metrics (afferent and efferent coupling, instability, abstractness, distance from the main sequence, cyclic dependencies, and used dependencies).

The metric `CRAP` (Change Risk Anti-Patterns) shows the risk of changing a method: a complex method without tests has a
high value. It is computed for all methods with a cyclomatic complexity and line coverage:
`complexity² × (1 − coverage)³ + complexity`. The value of classes, files, or packages is the maximum of all methods.

The second part consists of parsers for several report formats:

- Code Coverage
  - [Cobertura](https://cobertura.github.io/cobertura) code coverage results
  - [Open Clover](https://openclover.org) code coverage results
  - [Go Coverage](https://go.dev/doc/build-cover) results
  - [JaCoCo](https://www.jacoco.org) code coverage results
  - [LCOV](https://github.com/linux-test-project/lcov) code coverage results
  - [OpenCover](https://github.com/OpenCover/opencover) code coverage results
  - [VectorCAST](https://www.vector.com/int/en/products/products-a-z/software/vectorcast) code coverage results including MC/DC, Function, Function Call coverages
  - [TRACE32](https://www.lauterbach.com) code coverage results
* Mutation Coverage
  * [PIT](https://pitest.org/) mutation coverage results
  * [Stryker](https://stryker-mutator.io) mutation coverage results
- Test Results
  - [JUnit](https://junit.org) test results
  - [NUnit](https://nunit.org) test results
  - [XUnit](https://xunit.net) test results
* Software Metrics
  * [PMD software metrics](https://github.com/uhafner/codingstyle-pom/blob/main/pom.xml#L945-L960) via a patched version of [PMD](https://pmd.github.io/)
  * Architecture metrics of the Archimetrics Maven plugin, which writes its reports in the same format

All source code is licensed under the MIT license. Contributions to this library are welcome, please refer to the separate [CONTRIBUTING](CONTRIBUTING.md) document for details.
