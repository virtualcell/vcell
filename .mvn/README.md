# Why this directory exists

Maven sets `maven.multiModuleProjectDirectory` to the nearest ancestor directory that
contains `.mvn/`. With no such directory it falls back to the directory `mvn` was started
in, so `cd vcell-rest && mvn test` (as `ci.yml` does) resolves the root pom's vendored
repository, `file://${maven.multiModuleProjectDirectory}/lib/maven-repo`, to
`vcell-rest/lib/maven-repo`, which does not exist.

This directory pins the value to the repository root wherever `mvn` is run from.
vcell-rest's surefire and failsafe configuration passes it on to the test JVM, where
Quarkus's own Maven resolver needs it to find `lib/maven-repo` (see the comment there).

Keep the directory even if this file is the only thing in it.
