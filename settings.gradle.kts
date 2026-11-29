plugins {
    // Downloads a JDK 21 for the toolchain when the machine does not have one.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "balaio"

include("libs:reliability")
include("libs:vintem-sdk")
include("services:catalog")
include("services:orders")
include("services:shipping")
