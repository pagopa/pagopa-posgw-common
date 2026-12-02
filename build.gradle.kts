import com.diffplug.spotless.kotlin.KtfmtStep
import org.openapitools.generator.gradle.plugin.tasks.GenerateTask

plugins {
  kotlin("jvm") version "2.3.21"
  kotlin("plugin.spring") version "2.3.21"
  id("org.springframework.boot") version "4.1.1"
  id("io.spring.dependency-management") version "1.1.7"
  id("com.diffplug.spotless") version "8.9.0"
  id("com.dipien.semantic-version") version "2.0.0" apply false
  id("org.openapi.generator") version "7.27.0"
  `maven-publish`
  jacoco
}

group = "it.pagopa"

version = "1.3.0"

val mockitoKotlinVersion = "6.0.0"
val okhttpVersion = "5.5.1"
val MICROMETER_CONTEXT_PROPAGATION_VERSION = "1.2.1"

apply(plugin = "com.dipien.semantic-version")

java {
  toolchain {
    languageVersion = JavaLanguageVersion.of(25)
  }
}

repositories {
  mavenCentral()
}

val testsJar by
  tasks.registering(Jar::class) {
    archiveClassifier.set("tests")
    from(sourceSets.test.get().output)
  }

publishing {
  publications {
    create<MavenPublication>("mavenJava") {
      from(components["java"])
      artifact(testsJar)
    }
  }
  repositories {
    maven {
      name = "GitHubPackages"
      url = uri("https://maven.pkg.github.com/pagopa/pagopa-posgw-common")
      credentials {
        username = System.getenv("GITHUB_ACTOR")
        password = System.getenv("GITHUB_TOKEN")
      }
    }
  }
}

// Add generated java class from openapi to the source set of the project
sourceSets {
  main {
    java {
      srcDir(layout.buildDirectory.dir("generated/src/main/java"))
    }
  }
}

dependencies {
  implementation("io.micrometer:context-propagation:${MICROMETER_CONTEXT_PROPAGATION_VERSION}")
  implementation("org.springframework.boot:spring-boot-starter")
  implementation("org.springframework.boot:spring-boot-starter-data-mongodb-reactive")
  implementation("org.springframework.boot:spring-boot-starter-data-redis")
  implementation("org.springframework.boot:spring-boot-starter-webclient")
  implementation("org.jetbrains.kotlin:kotlin-reflect")
  implementation("io.projectreactor:reactor-core")
  implementation("io.projectreactor.netty:reactor-netty")
  implementation("io.projectreactor.kotlin:reactor-kotlin-extensions")
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-reactor")
  implementation("tools.jackson.module:jackson-module-kotlin")
  implementation("org.jetbrains.kotlin:kotlin-reflect")
  implementation("jakarta.annotation:jakarta.annotation-api")
  testImplementation("org.springframework.boot:spring-boot-starter-test")
  testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
  testImplementation("io.projectreactor:reactor-test")
  testImplementation("com.squareup.okhttp3:mockwebserver3:$okhttpVersion")
  testImplementation("org.mockito.kotlin:mockito-kotlin:$mockitoKotlinVersion")
  testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
  compilerOptions {
    freeCompilerArgs.addAll("-Xjsr305=strict", "-Xannotation-default-target=param-property")
  }
}

tasks.withType<Test>().configureEach {
  useJUnitPlatform()
  finalizedBy(tasks.jacocoTestReport)
}

tasks.bootJar {
  enabled = false
}

tasks.jar {
  archiveClassifier = ""
}

tasks.register<GenerateTask>("Node-Forwarder-api") {
  description = "Generate Node Forwarder API client"
  group = "openapi-generation"
  generatorName.set("java")
  remoteInputSpec.set(
    "https://raw.githubusercontent.com/pagopa/pagopa-infra/refs/tags/v1.919.2/src/domains/shared-app/api/node_forwarder_api/v1/_openapi.json.tpl"
  )
  outputDir.set(layout.buildDirectory.get().dir("generated").asFile.toString())
  invokerPackage.set("it.pagopa.ecommerce.commons.generated.nodeforwarder.v1.client")
  apiPackage.set("it.pagopa.ecommerce.commons.generated.nodeforwarder.v1.api")
  modelPackage.set("it.pagopa.ecommerce.commons.generated.nodeforwarder.v1.dto")
  generateApiDocumentation.set(false)
  generateApiTests.set(false)
  generateModelTests.set(false)
  generateModelDocumentation.set(false)
  library.set("webclient")
  modelNameSuffix.set("Dto")
  configOptions.set(
    mapOf(
      "useSpringBoot4" to "true",
      "useJackson3" to "true",
      "openApiNullable" to "false",
      "useJakartaEe" to "true",
      "dateLibrary" to "java8-localdatetime",
      "reactive" to "true",
      "hideGenerationTimestamp" to "true",
      "enumPropertyNaming" to "MACRO_CASE",
    )
  )
}

spotless {
  kotlin {
    target("**/*.kt")
    targetExclude("build/**/*")
    toggleOffOn()

    ktfmt().kotlinlangStyle().configure {
      it.setTrailingCommaManagementStrategy(KtfmtStep.TrailingCommaManagementStrategy.NONE)
      it.setRemoveUnusedImports(true)
    }

    trimTrailingWhitespace()
    endWithNewline()
  }

  kotlinGradle {
    target("**/*.kts")
    targetExclude("build/**/*.kts")
    toggleOffOn()

    ktfmt().googleStyle()

    trimTrailingWhitespace()
    endWithNewline()
  }

  java {
    target("**/*.java")
    targetExclude("build/**/*")
    toggleOffOn()

    eclipse().configFile("eclipse-style.xml")
    removeUnusedImports()

    trimTrailingWhitespace()
    endWithNewline()
  }
}

tasks.named("compileKotlin") {
  dependsOn("Node-Forwarder-api")
}

tasks.named("compileJava") {
  dependsOn("Node-Forwarder-api")
}

tasks.jacocoTestReport {
  dependsOn(tasks.test)
  reports {
    xml.required.set(true)
  }
}
