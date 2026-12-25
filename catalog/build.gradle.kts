plugins { id("org.jetbrains.kotlin.jvm"); application }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
application { mainClass.set("kz.naman.alkopoisk.CatalogKt") }
dependencies { implementation(project(":core")); implementation("org.json:json:20240303") }
