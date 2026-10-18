plugins {
    `java-library`
}

dependencies {
    // Every supported database driver. The plugin jars bundle all of them so
    // the database can be switched from config.yml alone.
    implementation("com.h2database:h2:2.3.232")
    implementation("org.mongodb:mongodb-driver-sync:5.13.0")
    implementation("org.mariadb.jdbc:mariadb-java-client:3.5.3")
    implementation("org.postgresql:postgresql:42.7.7")

    testImplementation("org.junit.jupiter:junit-jupiter:5.12.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
