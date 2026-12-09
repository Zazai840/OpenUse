# gradle/: the Gradle wrapper

The wrapper files `./gradlew` uses, so every machine and CI build with the same Gradle version.

- Do not edit these files by hand. Change the version with `./gradlew wrapper --gradle-version <version>` and commit the properties file and the jar together.
- A Gradle version change is a dependency change: say why in the pull request and show the app still builds.
