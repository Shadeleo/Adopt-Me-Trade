plugins {
    kotlin("jvm")
    application
}

dependencies {
    implementation(project(":core"))
    testImplementation(kotlin("test"))
}

application {
    mainClass = "fr.shadeleo.petvalues.desktop.MainKt"
    applicationDefaultJvmArgs = listOf("-Xmx500m", "-XX:InitiatingHeapOccupancyPercent=85", "-XX:G1HeapRegionSize=32m", "--enable-preview", "--enable-native-access=ALL-UNNAMED")
}

tasks.test {
    useJUnitPlatform()
    jvmArgs("--enable-preview", "--enable-native-access=ALL-UNNAMED")
}
