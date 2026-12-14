# Backend foundation study notes

| Topic | What this project does |
| --- | --- |
| Maven and dependency management | [pom.xml](../../backend/pom.xml) inherits Spring Boot's managed dependency and plugin versions. `verify` compiles Java 21 sources, runs tests, and creates the executable JAR. `dependency:tree` shows the resolved graph and which starter brought in each library. |
| Startup and application context | [SettleGuardApplication.java](../../backend/src/main/java/com/settleguard/SettleGuardApplication.java) calls `SpringApplication.run`. Spring builds an application context to configure, inject, and manage beans, then starts embedded Tomcat. Component scanning starts at `com.settleguard`. |
| Auto-configuration | Spring Boot uses dependencies, configuration properties, and existing beans to decide which infrastructure to configure. Here the starters and properties activate the HTTP server, datasource, Flyway, JPA, and Actuator. |
| JDBC and HikariCP | JDBC is the Java interface for SQL connections. The PostgreSQL driver communicates with the server. HikariCP reuses connections and limits concurrency in [application.yml](../../backend/src/main/resources/application.yml). Closing a borrowed connection normally returns it to the pool. |
| JPA and Hibernate | JPA defines persistence APIs. Hibernate is the provider. `ddl-auto: validate` checks mapped entities against the schema at startup. The foundation has no mapped entity yet, so PostgreSQL catalog checks verify the foundation table. |
| Flyway | [V1__create_organizations.sql](../../backend/src/main/resources/db/migration/V1__create_organizations.sql) creates the ownership root and seeds the demo organization. Flyway tracks the version and checksum in its history table and runs only pending migrations. Change an applied schema with a new migration. |
| Environment variables and Actuator | Spring resolves database credentials from process variables. Actuator exposes a loopback health endpoint with status only. Database availability contributes to the overall health status. |
| Integration testing | [SettleGuardApplicationTests.java](../../backend/src/test/java/com/settleguard/SettleGuardApplicationTests.java) builds the full context with a dedicated PostgreSQL test database, checks the migrated catalog and seed, and sends real HTTP requests to the random-port server. |

## Interview questions

1. How does Spring Boot dependency management differ from declaring a dependency directly?
2. Which conditions cause Spring Boot to create a datasource, and how could an application override it?
3. What happens when every HikariCP connection is in use?
4. How do Flyway migration validation and Hibernate schema validation differ?
5. What can this PostgreSQL integration test detect that a mocked repository test cannot?
