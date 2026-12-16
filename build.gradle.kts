import com.adarshr.gradle.testlogger.theme.ThemeType
import io.quarkus.gradle.tasks.QuarkusDev
import net.ltgt.gradle.errorprone.errorprone
import net.ltgt.gradle.nullaway.nullaway

plugins {
    java
    alias(libs.plugins.quarkus)
    alias(libs.plugins.extra.java.module.info)
    alias(libs.plugins.errorprone)
    alias(libs.plugins.nullaway)
    alias(libs.plugins.test.logger)
}

group = "com.faforever.server"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
    mavenLocal()
}

val mockitoAgent = configurations.create("mockitoAgent")

dependencies {
    errorprone(libs.nullaway)
    errorprone(libs.errorprone.core)

    implementation(enforcedPlatform(libs.quarkus.bom))
    implementation(libs.bundles.quarkus)
    implementation(libs.micrometer.java21)

    implementation(libs.jakarta.data.api)
    annotationProcessor(enforcedPlatform(libs.quarkus.bom))
    annotationProcessor(libs.quarkus.data.processor)

    implementation(libs.geoip2)
    implementation(libs.bundles.jsonschema)

    implementation(libs.lombok)
    annotationProcessor(libs.lombok)

    mockitoAgent(enforcedPlatform(libs.quarkus.bom))
    mockitoAgent(libs.mockito.core) {
        isTransitive = false
    }
    testImplementation(libs.bundles.quarkus.test)
    testImplementation(libs.hamcrest)
    testImplementation(libs.jsonassert)
    testImplementation(libs.json.schema.validator)
    testImplementation(libs.testcontainers)
    testImplementation(libs.awaitility)
}

testlogger {
    theme = ThemeType.STANDARD_PARALLEL
    showFullStackTraces = false
    showPassed = false
    showStandardStreams = false
}

extraJavaModuleInfo {
    deriveAutomaticModuleNamesFromFileNames = true
}

java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}

nullaway {
    jspecifyMode = true
    onlyNullMarked = true
}

tasks.withType<Test> {
    systemProperty("java.util.logging.manager", "org.jboss.logmanager.LogManager")
    val agentPath = mockitoAgent.asPath
    jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-javaagent:$agentPath") })
}

// The @QuarkusTest integration tests need Docker for Dev Services. Leave them out with ./gradlew test -PskipIntegrationTests
val skipIntegrationTests = providers.gradleProperty("skipIntegrationTests").isPresent
tasks.test {
    useJUnitPlatform {
        if (skipIntegrationTests) {
            excludeTags("integration")
        }
    }
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
    options.compilerArgs.add("-parameters")
    options.errorprone {
        disableAllChecks = true
        nullaway {
            error()
            assertsEnabled = true
            treatGeneratedAsUnannotated = true
            excludedFieldAnnotations.add("io.quarkus.test.InjectMock")
            excludedFieldAnnotations.add("io.quarkus.test.junit.mockito.InjectSpy")
        }
    }
}

tasks.withType<QuarkusDev> {
    notCompatibleWithConfigurationCache("Access disallowed types")
    // Dev mode uses the gitops-stack Tilt services by default. Switch to Dev Services containers with
    // ./gradlew quarkusDev -Dquarkus.profile=dev,devservices
    jvmArguments.add(
        providers.systemProperty("quarkus.profile")
            .orElse("dev,tiltservices")
            .map { "-Dquarkus.profile=$it" })
}
