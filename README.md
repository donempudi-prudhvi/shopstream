# ShopStream

[![build](https://github.com/donempudi-prudhvi/shopstream/actions/workflows/build.yml/badge.svg)](https://github.com/donempudi-prudhvi/shopstream/actions/workflows/build.yml)

An e-commerce backend made of five Spring Boot services. A customer places an order, stock is reserved, the payment is taken, and **if a step fails, the earlier ones are undone**.

**Java 21 · Spring Boot 4 · PostgreSQL · Flyway · Resilience4j · JWT · Testcontainers · Docker · Maven**

```mermaid
flowchart LR
    C(["Customer"]) -->|"register, login"| U["user-service<br/>issues JWTs"]
    C -->|"place order + JWT"| O["order-service<br/>runs the saga"]
    O -->|"1. price"| K["catalog-service"]
    O -->|"2. reserve stock"| I["inventory-service"]
    O -->|"3. charge"| P["payment-service"]

    style O fill:#e3f2fd,stroke:#1565c0,color:#000
```

Each service has its own PostgreSQL database, and none of them touches another one's tables. Every call, class by class, is drawn in [docs/REQUEST-FLOWS.md](docs/REQUEST-FLOWS.md).

## The problems it solves

| Problem | How it's handled |
|---|---|
| One order spans several databases, so one transaction can't cover it | A **saga** with an undo for each step: stock is released if payment is declined |
| A request arrives twice | **Idempotent** reserve, release, charge and refund: a repeat changes nothing |
| Ten customers want the same item at once | **Optimistic locking** with retries: never oversold, and nobody is refused while stock is left |
| Another service has a short hiccup | **Retries**, but only when the result is unknown, never after a clear "no" |
| payment-service is down | A **circuit breaker** stops calling it, and new orders are cancelled safely without being charged |
| A payment call times out, so nobody knows if the customer paid | The order stays `PENDING`, and a `settle` call asks payment-service later |

I stopped payment-service while orders were coming in, started it again, and counted: every unit of stock was accounted for. The details are in [Part 15](#part-15---when-a-service-is-slow-or-down).

**175 automated tests** cover this, including integration tests against a real PostgreSQL and tests with ten threads competing for the same stock. GitHub Actions runs all of them on every push to `main`.

## Run it

You need Java 21, Maven, Docker and `jq`.

```bash
git clone https://github.com/donempudi-prudhvi/shopstream.git
cd shopstream
docker compose -f infra/docker-compose.yml up -d
mvn clean install
mvn -T 5 spring-boot:run -pl catalog-service,user-service,inventory-service,payment-service,order-service
```

Then, in a second terminal, place an order:

```bash
EMAIL="me$(date +%s)@test.com"; PASS=$(uuidgen); JSON="Content-Type: application/json"
curl -s localhost:8082/api/auth/register -H "$JSON" -d "{\"email\":\"$EMAIL\",\"password\":\"$PASS\"}"
TOKEN=$(curl -s localhost:8082/api/auth/login -H "$JSON" -d "{\"email\":\"$EMAIL\",\"password\":\"$PASS\"}" | jq -r .accessToken)
ID=$(curl -s localhost:8081/api/products -H "$JSON" -d '{"name":"Headphones","price":1500.00}' | jq .id)
curl -s -X PUT localhost:8083/api/inventory/$ID -H "Authorization: Bearer $TOKEN" -H "$JSON" -d '{"quantity":10}'
curl -s localhost:8085/api/orders -H "Authorization: Bearer $TOKEN" -H "$JSON" -d "{\"items\":[{\"productId\":$ID,\"quantity\":2}]}" | jq
```

The order comes back `CONFIRMED`. Ask for 500 instead of 2 and it comes back `CANCELLED`.

## What's next

Kafka with a transactional outbox, then an API gateway, observability and Kubernetes.

## How I built it

I'm building this from scratch to learn, and the rest of this file is my notebook: every step in order, why I did it, and what went wrong. Good places to start:

- [Part 12 - inventory: stock and concurrency](#part-12---inventory-service-stock-reservations-and-checking-jwts)
- [Part 14 - order-service: the saga](#part-14---order-service-the-saga)
- [Part 15 - When a service is slow or down](#part-15---when-a-service-is-slow-or-down)
- [Part 17 - The mistakes I made, and what fixed them](#part-17---the-mistakes-i-made-and-what-fixed-them)

---

# Step by step process to build a java project
 
**I'm trying to build a java project. A backend-only system where customers place orders, stock is reserved, payment is processed, and notifications go out. I will be building this from scratch, listing every single detail, explaining wherever it is needed. If you want to build the same just read this file thoroughly.**
 
## Part 1 - Prerequisites - MacBook
- Download and install VS Code. [If you are unaware of this step, sort this out first.]
 
- Install SDKMAN - run below commands in terminal one after the other
````
curl -s "https://get.sdkman.io" | bash
 
source "$HOME/.sdkman/bin/sdkman-init.sh"
 
sdk version
````
   *`SDKMAN` help you switch between multiple versions of java while developing the application*
- You should see output containing the latest script and native versions:
````
SDKMAN!
script: 5.19.0
native: 0.5.0
````
- Install SDK Java using below commands
````
sdk install java -tem
sdk current java    
````
   - You should see below output 
   `21-tem`
 
- Install Docker 
    - Navigate to https://www.docker.com/products/docker-desktop/
    - Download docker and install as per your machine
    - Once installed, run `docker run hello-world` in your terminal, it should give some output like below
    `Hello from Docker! This message shows that your installation appears to be working correctly.`
 
- Install Maven and Git using below commands
    `brew install maven git`
 
- In VS Code, install Extension Pack for Java, Spring Boot Extension Pack, and Docker.
 
- Create a git repo online and initialise it with and connect that repo to your local machine.
 
## Part 2 - Creating Folders
- Create a folder named `shopsteam`, name this at your convinience.
- Create two sub-folders namely, `catalog-service` and `common`. We will get to know about more details shortly. 
 
## Part 3 - Understanding what we are about to write. 
- We are creating a Java project, we uses Maven and SpringBoot. 
- **Maven:** This is a build automation and dependency management tool for java projects. It does two jobs.
    - **Build Management:** It knows how to turn the standard java code into deliverables and run the standard lifecycle.(compile -> test -> package -> install).
    - **Dependency management:** You have to specify that you need a particular library in the pom file, maven gets that for you from the repository. For example , if you specify the `spring-boot-starter-web`in the pom file, maven downloads the libraries for you from maven central. 
    *Maven is a java program, runs on java, it requires a JDK to run in your local machine.*
- **SpringBoot:** It is a framework; the core library set for building Java applications. Its central idea is the IoC [Inversion of Control] container: you write classes, and Spring creates the objects (beans), wires them together (dependency injection), and manages their lifecycle. Around that core are modules for web (Spring MVC), data access, security, transactions, and so on. 
- The problem Spring Boot solves. Plain Spring needed a lot of manual configuration: XML or Java config for every bean, picking compatible versions of every library, installing and configuring an external Tomcat, and deploying a WAR to it. Spring Boot removes that.
 
### What Spring Boot actually adds
*this can be skipped, read this while you progress*
 
- **Starters:** one dependency like spring-boot-starter-web pulls in a tested bundle (Spring MVC, Jackson, embedded Tomcat, validation). This is the “set of libraries” part.
- **Auto-configuration:** at startup, Spring Boot inspects your classpath and configures beans for you. Tomcat is on the classpath, so it creates a web server. That’s why your app started with almost no code.
- **Embedded server:** Tomcat runs inside your jar, so you start the app with java -jar.
- **Version management:** the BOM you imported in the parent POM guarantees all those libraries are compatible.
- **Production features:**Actuator (the /actuator/health you called), externalized configuration (application.yml), and metrics.
- **Executable packaging:** the repackage step that produced your fat jar.
 
### POM File [Project Object Model]
- A POM is an XML file (`pom.xml`). Maven needs a POM file to build a Java application; without it, Maven doesn't know what to do. A `pom.xml` must be present in the root directory, plus one in each sub-module directory (if it is a multi-module project).
- The POM tells Maven:
  - **Who** the project is
  - **What** it needs
  - **How** to build it
  - **How** this file relates to other POM files
 
#### Important Tags in `pom.xml`
- **`<project>`**: The root tag containing standard XML namespace attributes (`xmlns`, `xmlns:xsi`, `xsi:schemaLocation`).
- **`<modelVersion>`**: The version of the POM schema itself (always `4.0.0` for Maven 2/3), telling Maven how to parse the file.
- **`<groupId>`**: A reverse-domain name identifying the organization or owner (e.g., `org.apache.maven`). Java package structures conventionally start with this name to ensure global uniqueness.
- **`<artifactId>`**: The unique name of the artifact (JAR/WAR) this project produces within its `groupId`.
- **`<version>`**: The version of your project (e.g., `1.0.0-SNAPSHOT`). During active development, append `-SNAPSHOT` so Maven fetches updates dynamically; without it, Maven treats the version as an immutable release.
- **`<packaging>`**: Defines the output type produced by the POM (`jar`, `war`, or `pom`). Defaults to `jar`. `war` packages a web application for external servers. `pom` produces no code artifact—only configuration and structure (always used for parent POMs).
- **Parent vs. Child POMs**:
  - **Parent/Aggregator POM**: Located in the root directory (`<packaging>pom</packaging>`). Uses `<modules>` to list sub-module folders and centralizes shared configurations.
  - **Child POM**: Located in a sub-module folder. Uses the `<parent>` tag—which **must** include the parent's `<groupId>`, `<artifactId>`, and `<version>`—to inherit settings.
  - **Rule of thumb**: One POM per component that gets built or versioned independently. Put shared configuration in the parent POM, and module-specific settings in the child POM.
- **`<properties>`**: Defines reusable variables and build settings such as Java version, Spring Boot version, and source encoding (`UTF-8`).
- **`<dependencyManagement>`**: Centralizes dependency versions, scopes, and exclusions without actually downloading or adding them to the classpath.
  - Used in parent POMs so child modules can declare dependencies without specifying `<version>`, or in single POMs to override transitive dependency versions.
  - When importing a Bill of Materials (BOM), set `<type>pom</type>` and `<scope>import</scope>`.
- **`<dependencies>`**: Declares the actual libraries required by the current project/module to compile, test, and run.
- **`<build>`**: Controls how the project is compiled, packaged, and tested.
  - Any plugin placed directly inside `<build><plugins>` executes automatically during the build lifecycle of the current project and all its children.
  - Also allows customizing default paths (`<sourceDirectory>`, `<outputDirectory>`), packaging non-Java files like `.yml` or `.properties` (`<resources>`), and setting the output artifact name (`<finalName>`).
- **`<pluginManagement>`**: Nested inside `<build>`, it works like `<dependencyManagement>` but for Maven plugins. It standardizes plugin versions and configurations across modules without running them automatically; a child module only runs the plugin if it explicitly declares the plugin's `groupId` and `artifactId` in its own `<build><plugins>` section.
- **`<executions>`**: Nested inside a `<plugin>`, it defines what tasks a plugin runs and when:
  - **`<id>`**: A unique identifier for the execution block (useful for running a plugin multiple times with different settings or overriding it in a child POM).
  - **`<phase>`**: Binds the execution to a standard Maven lifecycle step (e.g., `compile`, `test`, `package`, `verify`). Uses the goal's default phase if omitted.
  - **`<goals>`**: Lists the specific plugin tasks (Mojos) to run (e.g., `shade`, `copy-resources`, `repackage`).
  - **`<configuration>`**: Optional parameters that apply only to that specific execution, overriding plugin-level settings.
 
> **Key Takeaway:** In Apache Maven, a **dependency** is a library that your application's code needs to compile and run, while a **plugin** is a tool that Maven itself uses to build, test, and package your project. Simply put, **dependencies are for your code, and plugins are for Maven**.
 
### application.yaml
- In SpringBoot applications, `application.yaml` or `application.yml` is a central configuration file that used to customize the behaviour of the application without modifying the source code. On start-up spring reads the key value pairs and use them to configure third party libraries, application context and custom beans. 
- **The core essence of application.yaml:**
    - `Externalised configurations` : Also known as separation of concerns, it separates the business logic with configurations like database url, credentials, port on which app runs, api keys without recomipiling the java code. 
    - `Auto-Configuration Control` : We can use this to control default configurations, for example, embedded Tomcat server runs on 8080 port by default, we can override this if needed. 
    - `Readability` : The indentation allows to read the configurations without any issues.
 
- **Understanding few keys**
    - `server` : Web server, Spring Boot's default embedded Tomcat runs on `8080` port, we can override it to `8081`, `server.port:8081`
    - `spring.application`: Application identity, I used it to provide the logical name to the application using `spring.application.name`
    - `spring.datasource`: Specifies the database url, credentials 
    - `spring.jpa` : Specifies JPA & Hibernate Behavior, e.g. `ddl-auto: validate` and `open-in-view: false`can be specifed in this. 
    - `management` : Spring Boot Actuator, which provides production monitoring endpoints.
    - `spring.profiles`: Activates environment-specific overrides (active: dev or prod) or groups multiple profiles together.
    - `spring.security / spring.kafka / spring.data.redis`: Infrastructure blocks that follow the exact same auto-configuration pattern whenever you add those starters to your pom.xml or build.gradle
    - `logging`: Controls log levels per package
**see application.yaml as a reference**
 
---
 
# Everything below is what I actually built, in the order I built it
 
Everything above is the theory I needed before starting. From here on it's the real project: the commands I ran, the files I wrote, and the mistakes I made along the way (there were a lot, and I've kept them, because they taught me more than the parts that worked first time).
 
## The plan
 
The project is called **ShopStream**. The idea is a set of small services that talk to each other:
 
| Service | What it does | Port |
|---|---|---|
| `catalog-service` | products, CRUD over REST | 8081 |
| `user-service` | registration, login, issues JWTs | 8082 |
| `order-service` | places orders, owns the saga | 8085 |
| `inventory-service` | stock levels, idempotent reserve and release | 8083 |
| `payment-service` | simulated payments, idempotent charge and refund | 8084 |
| `notification-service` | consumes events, "sends" emails (later) | - |
| `api-gateway` | single entry point (later) | - |
 
Infrastructure all runs in Docker on my laptop: PostgreSQL (one database per service), and later Kafka, Redis, Prometheus, Grafana and Jaeger.
 
I'm not going to pretend microservices is the right call for an app this size. Most real teams would start with one modular monolith. I'm doing it this way because it's the only honest way to practise sagas, the outbox pattern, resilience and tracing.
 
Where I've got to so far:
 
- Maven multi-module skeleton, written by hand
- `catalog-service`: full CRUD on PostgreSQL, Flyway migrations, validation, error handling, three layers of tests
- `user-service`: register, login, BCrypt password hashing, signed JWTs, tests
- `inventory-service`: stock and reservations with optimistic locking, idempotent reserve and release, protected by the JWTs that user-service issues, four layers of tests including a concurrency test, and a retry for requests that lose a version race
- `payment-service`: simulated payments with idempotent charge and refund, `BigDecimal` money, three layers of tests
- `order-service`: the saga that ties the others together, with HTTP clients, timeouts and compensation when a step fails, four layers of tests
- Resilience in `order-service`: retries, a circuit breaker around payment, and a way to settle orders whose payment result is unknown
- Git history cleaned up
 
## The big picture first
 
This is the diagram I wish I'd had on day one. Two halves: what happens when you build, and what happens when you run.
 
````mermaid
flowchart LR
    subgraph BUILD["Build time (Maven)"]
        POM["pom.xml files"] --> MVN["Maven"]
        MVN --> DEPS["Download dependencies<br/>Spring Boot, Hibernate,<br/>Flyway, Postgres driver"]
        DEPS --> COMPILE["Compile + Test + Package"]
        COMPILE --> JAR["Executable fat jar"]
    end
 
    subgraph RUN["Run time (java -jar)"]
        JAR --> START["App starts"]
        START --> S1["1. Read application.yml"]
        S1 --> S2["2. Connect to Postgres"]
        S2 --> S3["3. Flyway runs migrations"]
        S3 --> S4["4. Hibernate validates entities"]
        S4 --> S5["5. Beans created and wired"]
        S5 --> S6["6. Tomcat listens on the port"]
    end
 
    DOCKER[("Postgres in Docker<br/>defined by docker-compose.yml")]
    S2 <--> DOCKER
    S3 --> DOCKER
````
 
Two things I got wrong in my own first drawing, so I'm writing them down:
 
1. Spring is not a separate box sitting next to the app. It's inside the jar. My code is built on top of it, and Spring Boot runs inside the same process.
2. Docker doesn't "feed" the app anything. The app runs on my Mac, Postgres runs in a container, and `localhost:5432` is the bridge between them.
 
The order of the startup steps matters. Flyway has to run before Hibernate validates, otherwise `ddl-auto: validate` would complain about tables that don't exist yet.
 
---
 
## Part 4 - The Maven skeleton, by hand
 
I deliberately did **not** use Spring Initializr. Writing the POMs myself is how I actually learned what they do.
 
### Folder layout
 
````
shopstream/
├── pom.xml              (parent)
├── .gitignore
├── README.md
├── common/
│   └── pom.xml
├── catalog-service/
│   └── pom.xml
└── user-service/
    └── pom.xml
````
 
### The parent `pom.xml`
 
The parent has packaging `pom`, lists all the modules, sets the Java version, and imports the Spring Boot BOM so I never write a version number next to a Spring dependency.
 
````xml
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>
    <groupId>com.dprudhvi.shopstream</groupId>
    <artifactId>shopstream</artifactId>
    <version>1.0.0-SNAPSHOT</version>
    <packaging>pom</packaging>
 
    <modules>
        <module>common</module>
        <module>catalog-service</module>
        <module>user-service</module>
    </modules>
 
    <properties>
        <java.version>21</java.version>
        <maven.compiler.release>${java.version}</maven.compiler.release>
        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
        <spring-boot.version>4.1.2</spring-boot.version>
    </properties>
 
    <dependencyManagement>
        <dependencies>
            <dependency>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-dependencies</artifactId>
                <version>${spring-boot.version}</version>
                <type>pom</type>
                <scope>import</scope>
            </dependency>
        </dependencies>
    </dependencyManagement>
 
    <build>
        <pluginManagement>
            <plugins>
                <plugin>
                    <groupId>org.springframework.boot</groupId>
                    <artifactId>spring-boot-maven-plugin</artifactId>
                    <version>${spring-boot.version}</version>
                    <executions>
                        <execution>
                            <goals>
                                <goal>repackage</goal>
                            </goals>
                        </execution>
                    </executions>
                </plugin>
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-compiler-plugin</artifactId>
                    <configuration>
                        <parameters>true</parameters>
                    </configuration>
                </plugin>
            </plugins>
        </pluginManagement>
    </build>
</project>
````
 
A few things worth understanding here, in plain words:
 
- **`<type>pom</type>` and `<scope>import</scope>`** on the BOM are what make the import work. The BOM is a list of "these library versions are known to work together". Importing it means every dependency I declare later without a version gets a tested one.
- **`<packaging>pom</packaging>`** is mandatory on the parent. A project that lists `<modules>` can't be a jar.
- **The `maven-compiler-plugin` block** keeps parameter names in the compiled classes. I'll explain why this matters in the mistakes section, it cost me an hour.
- Maven treats **inheritance** (`<parent>`) and **aggregation** (`<modules>`) as two separate relationships. My root POM happens to do both.
 
### A child `pom.xml`
 
````xml
<project ...same header as the parent...>
    <modelVersion>4.0.0</modelVersion>
 
    <parent>
        <groupId>com.dprudhvi.shopstream</groupId>
        <artifactId>shopstream</artifactId>
        <version>1.0.0-SNAPSHOT</version>
    </parent>
 
    <artifactId>common</artifactId>
</project>
````
 
The three values inside `<parent>` have to match the parent's own coordinates character for character. If they don't, Maven says "Non-resolvable parent POM". The child doesn't repeat `groupId` or `version`, it inherits them. The packaging defaults to `jar`, which is why I don't write it.
 
### `.gitignore`
 
````
target/
.idea/
*.iml
.DS_Store
*.log
.vscode/
````
 
I got this wrong at first. More on that in the git section.
 
### Building it
 
````
mvn clean install
````
 
At the end, the **Reactor Summary** lists every module with SUCCESS next to it. That's the proof that the structure works.
 
### Why Maven downloads so much on the first build
 
I was confused by the wall of "Downloading from central" lines. The reason: Maven's core is tiny and does nothing on its own. Every real job is done by a plugin.
 
| Lifecycle phase | Plugin that does the work |
|---|---|
| `clean` | `maven-clean-plugin` |
| `compile` | `maven-compiler-plugin` |
| `test` | `maven-surefire-plugin` |
| `package` | `maven-jar-plugin` |
| `install` | `maven-install-plugin` |
 
Plugins are just artifacts, so they come from Maven Central the same way libraries do. They get cached in `~/.m2/repository`, which is why the second build is so much faster. Each plugin also has its own dependencies, so the download tree is bigger than you'd guess.
 
### The commands, and what each one actually does
 
| Command | What it does |
|---|---|
| `mvn clean install` | Deletes `target/`, then compiles, tests, packages, and copies the result into `~/.m2`. Builds the jar, doesn't start the app. |
| `mvn spring-boot:run -pl catalog-service` | Starts the app straight from compiled classes through Maven. Quick for development. `-pl` means "project list", so only that module. |
| `java -jar catalog-service/target/<name>.jar` | Starts the packaged fat jar with plain Java. This is what a Docker container will do later. |
 
`mvn clean run` doesn't exist. `run` is a goal of the spring-boot plugin, so the correct form is `spring-boot:run`.
 
---
 
## Part 5 - Turning catalog-service into a real Spring Boot app
 
### Dependencies in `catalog-service/pom.xml`
 
No versions anywhere, the BOM handles them.
 
````xml
<dependencies>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-web</artifactId>
    </dependency>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-actuator</artifactId>
    </dependency>
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-test</artifactId>
        <scope>test</scope>
    </dependency>
</dependencies>
 
<build>
    <plugins>
        <plugin>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-maven-plugin</artifactId>
        </plugin>
    </plugins>
</build>
````
 
Note the plugin appears twice in the project: **declared** with a version and the `repackage` execution in the parent's `pluginManagement`, and **activated** in the child with just groupId and artifactId. Declaring does nothing by itself. The child's entry is what switches it on. I left it out of `common` on purpose, since a shared library should stay a plain jar.
 
### The main class
 
Folder path: `catalog-service/src/main/java/com/dprudhvi/shopstream/catalog/`
 
````java
package com.dprudhvi.shopstream.catalog;
 
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
 
@SpringBootApplication
public class CatalogServiceApplication {
 
    public static void main(String[] args) {
        SpringApplication.run(CatalogServiceApplication.class, args);
    }
}
````
 
`@SpringBootApplication` goes on the **class**, not on the `main` method. I put it on the method the first time and the compiler told me the annotation wasn't applicable.
 
### `application.yml`
 
````yaml
spring:
  application:
    name: catalog-service
 
server:
  port: 8081
 
management:
  endpoints:
    web:
      exposure:
        include: health,info
````
 
Only `health` and `info` are exposed. Other actuator endpoints like `env` and `heapdump` can leak sensitive details, so they stay off.
 
### Checking it runs
 
````
mvn spring-boot:run -pl catalog-service
curl http://localhost:8081/actuator/health
````
 
Expected: `{"status":"UP"}`.
 
### What the repackage step did to the jar
 
After `mvn clean install` the `target/` folder has two files:
 
- `catalog-service-<version>.jar` is the executable fat jar. It contains my classes, every dependency jar, and embedded Tomcat, under a `BOOT-INF` folder.
- `catalog-service-<version>.jar.original` is the plain jar Maven built first. The Spring Boot plugin renamed it and wrote the fat jar under the normal name.
 
You can see the difference with `jar tf <file> | head -20`. Only the repackaged one has `BOOT-INF`.
 
---
 
## Part 6 - PostgreSQL in Docker
 
I didn't install Postgres on my Mac. It runs as a container.
 
A container isn't a full virtual machine. It's an isolated process sharing the host's kernel with its own filesystem. On a Mac there's one extra layer, since Docker Desktop runs a small Linux VM and the containers live inside that.
 
### `infra/docker-compose.yml`
 
````yaml
services:
  postgres:
    image: postgres:16
    container_name: shopstream-postgres
    environment:
      POSTGRES_USER: shopstream
      POSTGRES_PASSWORD: shopstream
      POSTGRES_DB: catalog_db
    ports:
      - "5432:5432"
    volumes:
      - postgres_data:/var/lib/postgresql/data
 
  postgres-user:
    image: postgres:16
    container_name: shopstream-postgres-user
    environment:
      POSTGRES_USER: shopstream
      POSTGRES_PASSWORD: shopstream
      POSTGRES_DB: user_db
    ports:
      - "5433:5432"
    volumes:
      - postgres_user_data:/var/lib/postgresql/data

  postgres-inventory:
    image: postgres:16
    container_name: shopstream-postgres-inventory
    environment:
      POSTGRES_USER: shopstream
      POSTGRES_PASSWORD: shopstream
      POSTGRES_DB: inventory_db
    ports:
      - "5434:5432"
    volumes:
      - postgres_inventory_data:/var/lib/postgresql/data

  postgres-payment:
    image: postgres:16
    container_name: shopstream-postgres-payment
    environment:
      POSTGRES_USER: shopstream
      POSTGRES_PASSWORD: shopstream
      POSTGRES_DB: payment_db
    ports:
      - "5435:5432"
    volumes:
      - postgres_payment_data:/var/lib/postgresql/data

  postgres-order:
    image: postgres:16
    container_name: shopstream-postgres-order
    environment:
      POSTGRES_USER: shopstream
      POSTGRES_PASSWORD: shopstream
      POSTGRES_DB: order_db
    ports:
      - "5436:5432"
    volumes:
      - postgres_order_data:/var/lib/postgresql/data
 
volumes:
  postgres_data:
  postgres_user_data:
  postgres_inventory_data:
  postgres_payment_data:
  postgres_order_data:
````
 
Things I had to get my head around:
 
- **`postgres:16`** is `name:tag`. The tag picks the version. An image is the read-only package, a container is a running instance of it. Like a class and an object.
- **Two `volumes:` keys** aren't a mistake. The one inside the service is the **mount** ("this folder is backed by that volume"). The top-level one is the **declaration** (Compose requires named volumes to be declared).
- **`/var/lib/postgresql/data`** is a path inside the container, where the image stores its files. With the named volume mounted there, the data lives in Docker's managed storage and survives the container being removed.
- **The port mappings** are `"5432:5432"`, `"5433:5432"`, `"5434:5432"`, `"5435:5432"` and `"5436:5432"`. The left side is the Mac, the right side is the container. Two containers can't both claim 5432 on the Mac, but each can listen on 5432 inside its own container.
- **The `POSTGRES_*` variables** are only read the first time, when the data directory is empty. Changing them later does nothing unless you delete the volume.
- YAML lists need the leading `- `, and `ports` / `volumes` must sit at the same level as `environment`. I nested them under `environment` once and Compose read them as environment variables.
 
### Commands I use all the time
 
````
docker compose up -d          # start in the background
docker ps                     # what's running
docker compose stop           # stop, keep data
docker compose down           # remove containers, KEEP volumes
docker compose down -v        # remove containers AND volumes (data is gone)
docker volume ls
docker logs shopstream-postgres
````
 
I did press `docker compose down` by accident once. Nothing was lost, because the data lives in the named volumes. Only `-v` deletes them.
 
### Getting into the database
 
````
docker exec -it shopstream-postgres psql -U shopstream -d catalog_db
````
 
Reading it left to right: run a command **inside an already running container** (`exec`), interactively with a terminal (`-it`), in the container named `shopstream-postgres`, and the command is the `psql` client, logged in as `shopstream` on database `catalog_db`.
 
Useful inside `psql`:
 
````
\dt                  list tables
\d product           show columns and constraints
\x                   toggle expanded display for wide rows
\pset pager off      stop the (END) pager from appearing
\q                   quit
````
 
Every SQL statement needs a semicolon. If the prompt turns into `catalog_db-#`, it's waiting for more input, so type `;`.
 
---
 
## Part 7 - JPA, Flyway and the datasource
 
### New dependencies for catalog-service
 
````xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-data-jpa</artifactId>
</dependency>
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-validation</artifactId>
</dependency>
<dependency>
    <groupId>org.postgresql</groupId>
    <artifactId>postgresql</artifactId>
    <scope>runtime</scope>
</dependency>
<dependency>
    <groupId>org.flywaydb</groupId>
    <artifactId>flyway-core</artifactId>
</dependency>
<dependency>
    <groupId>org.flywaydb</groupId>
    <artifactId>flyway-database-postgresql</artifactId>
</dependency>
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-flyway</artifactId>
</dependency>
````
 
The last one is a **Spring Boot 4 thing**. In Boot 3, `flyway-core` alone was enough to trigger auto-configuration. In Boot 4 it isn't. I only found this out because Flyway silently did nothing: the app started, health said UP, and no tables appeared. Adding `spring-boot-starter-flyway` fixed it. The driver is `runtime` scope because my code never calls it directly. Flyway 10+ also needs `flyway-database-postgresql` as a separate module.
 
### Datasource config
 
````yaml
spring:
  application:
    name: catalog-service
  datasource:
    url: jdbc:postgresql://localhost:5432/catalog_db
    username: shopstream
    password: shopstream
  jpa:
    hibernate:
      ddl-auto: validate
    open-in-view: false
````
 
- **`ddl-auto: validate`**: Hibernate only checks that my entities match the tables. It never changes the schema. Flyway owns the schema.
- **`open-in-view: false`**: stops Spring holding a database connection for the entire web request, including JSON serialization. That hurts under load.
- **`localhost`** works because my app runs on the Mac and Postgres is published on the Mac's port. When the app itself goes into a container, the host will become the service name instead.
- The password is committed to git. That's acceptable for a throwaway local value. Later it moves to environment variables and Kubernetes secrets.
 
### The migration
 
`catalog-service/src/main/resources/db/migration/V1__create_product_table.sql`
 
````sql
CREATE TABLE product (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    price NUMERIC(10,2) NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL
);
````
 
Notes:
 
- The file name is strict: capital `V`, version, **two underscores**, description. One underscore or a lowercase `v` and Flyway silently ignores the file.
- `NUMERIC(10,2)` for money, never a float. Postgres has no `NUMBER` or `DATETIME`, those are Oracle and MySQL types.
- In a column definition the order is type, then `DEFAULT`, then `NOT NULL`.
- **Never edit a migration after it has run.** Flyway stores a checksum of each applied file in `flyway_schema_history`, and a changed file makes startup fail. Fixes go in a new `V2__...sql`.
 
To check it ran: `SELECT * FROM flyway_schema_history;` should show version 1 with `success = t`.
 
---
 
## Part 8 - The layers
 
This is the vertical slice every service will copy.
 
````mermaid
flowchart LR
    C["curl / client"] -->|HTTP| CT["Controller<br/>HTTP only, no logic"]
    CT --> SV["Service<br/>business logic,<br/>transactions"]
    SV --> RP["Repository<br/>Spring Data JPA"]
    RP --> DB[("PostgreSQL")]
    DB --> RP
    RP --> SV
    SV --> CT
    CT --> C
````
 
The controller never touches the repository. The service owns the transaction boundary and later the business rules, so when the saga arrives there's one obvious place for them.
 
Packages under `com.dprudhvi.shopstream.catalog`: `entity`, `repository`, `dto`, `service`, `controller`, `exception`.
 
### Entity
 
````java
@Entity
@Table(name = "product")
public class Product {
 
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String name;
    private String description;
    private BigDecimal price;
 
    @Generated(event = EventType.INSERT)
    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;
 
    public Product() {}
 
    // getters and setters
}
````
 
Points I'd forget otherwise:
 
- JPA annotations come from **`jakarta.persistence`**, never `javax.persistence`.
- `IDENTITY` matches how `BIGSERIAL` works: the database generates the id.
- `price` is `BigDecimal`.
- `createdAt` is filled by the database default, so I mark it not insertable and not updatable. But then after `save`, the Java object still has `createdAt == null`. The fix is `@Generated(event = EventType.INSERT)` from **`org.hibernate.annotations.Generated`** (not the `javax` or `jakarta.annotation` ones that VS Code offers first), which makes Hibernate read the value back after the insert.
- The no-arg constructor must be **public**, otherwise `new Product()` doesn't compile from the service package.
- Fields start lowercase. I wrote `Description` once and it only worked by accident of the naming strategy.
 
### Repository
 
````java
public interface ProductRepository extends JpaRepository<Product, Long> {
}
````
 
No implementation. At startup Spring Data scans for interfaces extending its repository types and generates a working implementation as a proxy. It must be `public`, and no `@Repository` annotation is needed.
 
### DTOs as records
 
````java
public record ProductRequest(
        @NotBlank @Size(max = 255) String name,
        String description,
        @NotNull @Positive BigDecimal price) {}
 
public record ProductResponse(
        Long id, String name, String description, BigDecimal price, Instant createdAt) {}
````
 
I first wrote these as classes with private fields and a constructor. Jackson couldn't serialize them because there were no getters. A record gives the constructor, accessors, `equals`, `hashCode` and `toString` in one line, and Jackson handles it. DTOs exist so the API isn't welded to the table: I choose what leaves the system.
 
### Service
 
````java
@Service
public class ProductService {
 
    private final ProductRepository repository;
 
    public ProductService(ProductRepository repository) {
        this.repository = repository;
    }
 
    @Transactional
    public ProductResponse create(ProductRequest request) {
        Product product = new Product();
        apply(request, product);
        return toResponse(repository.saveAndFlush(product));
    }
 
    @Transactional(readOnly = true)
    public ProductResponse getById(Long id) {
        return toResponse(repository.findById(id)
                .orElseThrow(() -> new ProductNotFoundException(id)));
    }
 
    @Transactional(readOnly = true)
    public List<ProductResponse> list() {
        return repository.findAll().stream().map(this::toResponse).toList();
    }
 
    @Transactional
    public ProductResponse update(Long id, ProductRequest request) {
        Product product = repository.findById(id)
                .orElseThrow(() -> new ProductNotFoundException(id));
        apply(request, product);
        return toResponse(repository.saveAndFlush(product));
    }
 
    @Transactional
    public void delete(Long id) {
        if (!repository.existsById(id)) {
            throw new ProductNotFoundException(id);
        }
        repository.deleteById(id);
    }
 
    private ProductResponse toResponse(Product p) {
        return new ProductResponse(p.getId(), p.getName(), p.getDescription(),
                p.getPrice(), p.getCreatedAt());
    }
 
    private void apply(ProductRequest request, Product product) {
        product.setName(request.name());
        product.setPrice(request.price());
        product.setDescription(request.description());
    }
}
````
 
Things that tripped me up:
 
- **Constructor injection** with a single constructor needs no `@Autowired`. It's preferred over field injection because the dependency can be `final` and the class is trivially testable.
- My first `update` created `new Product()`, which has no id, so it **inserted a second row** instead of updating. Update has to load the existing entity, change it, and save that.
- `apply` is `void` and takes the entity as a parameter. It modifies the object in place, so both `create` and `update` can reuse it.
- `saveAndFlush` takes one entity. `saveAll` is the bulk version. I kept it one at a time because a REST create is naturally one resource, and bulk raises awkward questions (what if item 3 of 10 fails validation?). Also, `IDENTITY` ids disable Hibernate's insert batching, so a real bulk path would need a different approach.
- `@Transactional(readOnly = true)` on reads, plain `@Transactional` on writes.
 
### Controller
 
````java
@RestController
@RequestMapping("/api/products")
public class ProductController {
 
    private final ProductService service;
 
    public ProductController(ProductService service) {
        this.service = service;
    }
 
    @PostMapping
    public ResponseEntity<ProductResponse> create(@Valid @RequestBody ProductRequest request) {
        ProductResponse response = service.create(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(response.id())
                .toUri();
        return ResponseEntity.created(location).body(response);
    }
 
    @GetMapping("/{id}")
    public ProductResponse getById(@PathVariable Long id) {
        return service.getById(id);
    }
 
    @GetMapping
    public List<ProductResponse> list() {
        return service.list();
    }
 
    @PutMapping("/{id}")
    public ProductResponse update(@PathVariable Long id,
                                  @Valid @RequestBody ProductRequest request) {
        return service.update(id, request);
    }
 
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}
````
 
`@Valid` is what actually triggers the validation annotations on the record. Without it they're ignored. Status codes: 201 with a `Location` header on create, 200 on reads and update, 204 on delete.
 
### Trying it with curl
 
````
curl -i -X POST http://localhost:8081/api/products -H "Content-Type: application/json" -d '{"name":"Keyboard","description":"Mechanical","price":4500.00}'
curl -i http://localhost:8081/api/products
curl -i http://localhost:8081/api/products/1
curl -i -X PUT http://localhost:8081/api/products/1 -H "Content-Type: application/json" -d '{"name":"Keyboard Pro","description":"Updated","price":5200.00}'
curl -i -X DELETE http://localhost:8081/api/products/1
````
 
To see the rows in the database:
 
````
docker exec -it shopstream-postgres psql -U shopstream -d catalog_db -c "SELECT * FROM product;"
````
 
---
 
## Part 9 - Error handling
 
One class turns exceptions into consistent HTTP responses, using Spring's `ProblemDetail` (the standard RFC 9457 error shape).
 
````java
@RestControllerAdvice
public class GlobalExceptionHandler {
 
    @ExceptionHandler(ProductNotFoundException.class)
    public ProblemDetail handleNotFound(ProductNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        problem.setTitle("Product Not Found");
        return problem;
    }
 
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleInvalidInput(MethodArgumentNotValidException ex) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        problem.setTitle("Validation failed");
        problem.setDetail("One or more fields are invalid");
        Map<String, String> errors = ex.getFieldErrors().stream().collect(
                Collectors.toMap(FieldError::getField,
                        e -> e.getDefaultMessage() != null ? e.getDefaultMessage() : "Invalid value",
                        (existing, replacement) -> existing));
        problem.setProperty("errors", errors);
        return problem;
    }
}
````
 
The merge function `(existing, replacement) -> existing` stops a crash when one field fails two constraints. And `ProductNotFoundException` is just a `RuntimeException` whose constructor takes the id and builds a message.
 
A malformed JSON body throws a different exception (`HttpMessageNotReadableException`) and doesn't reach the 400 handler above. Spring's default handles it for now.
 
---
 
## Part 10 - Testing
 
Three layers, each answering a different question.
 
````mermaid
flowchart TB
    A["Integration test<br/>Testcontainers + real Postgres<br/>few, slow, high confidence"]
    B["Web slice test<br/>@WebMvcTest + MockMvc<br/>HTTP behaviour, no database"]
    C["Unit tests<br/>Mockito, no Spring<br/>many, milliseconds"]
    A --- B --- C
````
 
### Who provides what
 
Everything arrives through one dependency, `spring-boot-starter-test`:
 
- **JUnit 5 (Jupiter)** is the test framework. It finds and runs tests.
- **Mockito** creates the fake objects (`@Mock`, `when(...)`, `verify(...)`).
- **`mockito-junit-jupiter`** is the bridge: `@ExtendWith(MockitoExtension.class)` tells JUnit to let Mockito create the mocks before each test.
- **`maven-surefire-plugin`** is what runs them during the `test` phase, which is why `mvn clean install` runs the tests too.
 
### Unit tests (no Spring)
 
`ProductServiceTest` mocks the repository. It's a plain Java test, so it runs in milliseconds. It uses Arrange, Act, Assert, and covers all five service methods including the failure paths.
 
Techniques worth remembering:
 
- `ArgumentCaptor<Product>` lets me check what the service handed to `saveAndFlush`. That proves `apply` copied the request fields, and that the id was still null at that point (the database assigns it later).
- `thenAnswer(inv -> inv.getArgument(0))` makes the mock return whatever was passed in, like a real save.
- `verify(repository, never()).saveAndFlush(any())` proves the service stopped at the 404.
- `assertThrows` returns the exception, so I can check the message too.
- `BigDecimal` equality uses `equals`, so `4500.00` and `4500.0` differ. Build expected values with the same scale.
- Mockito's strict stubs fail a test that stubs something never used (`UnnecessaryStubbingException`).
- Test data comes from small private factory methods that return a **fresh** object each call. A shared mutable field would let tests affect each other. (`@TestFactory` in JUnit is something else entirely, it generates dynamic tests.)
 
I set ids on test entities because the mocked repository isn't a database, so I'm playing its role. Production code never sets the id.
 
### Web slice tests
 
`ProductControllerTest` uses `@WebMvcTest(ProductController.class)`. It loads only the web layer: controllers, JSON conversion, validation, and the `@RestControllerAdvice`. The service is replaced with `@MockitoBean`. This is why it needs a Spring context while the service test doesn't: routing, `@Valid`, JSON and exception handlers only exist inside a context.
 
`MockMvc` sends fake HTTP requests straight into Spring MVC, no Tomcat and no port. `post`, `get`, `put`, `delete` are **static imports** from `MockMvcRequestBuilders`, which is why VS Code didn't suggest them until the import existed.
 
Cases covered: create 201 with `Location`, create 400 with field errors, get found, get 404, list, update 200, update 400, update 404, delete 204. I originally forgot PUT, which is exactly the kind of gap a coverage list catches.
 
In tests the `Location` header is `http://localhost/api/products/1` (no port), so I assert with `endsWith`.
 
### Integration tests with Testcontainers
 
`ProductIntegrationTest` starts a real throwaway Postgres container from inside the test:
 
````java
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ProductIntegrationTest {
 
    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");
 
    @Autowired
    private MockMvc mockMvc;
    // full lifecycle: create -> read -> update -> read -> delete -> 404
}
````
 
`@ServiceConnection` overrides the datasource, so the test never touches my compose database. On startup Flyway runs V1 against the fresh container and Hibernate validates against it, so a broken migration or an entity/column mismatch fails the whole class. It also proves `createdAt` comes back non-null, which verifies the `@Generated` fix. Docker Desktop must be running.
 
### Spring Boot 4 differences I ran into
 
Spring Boot 4 split the test support into per-technology modules, so Boot 3 muscle memory doesn't work:
 
| Thing | Boot 4 form |
|---|---|
| Web test starter | `spring-boot-starter-webmvc-test` (test scope) |
| `@WebMvcTest` | `org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest` |
| `@AutoConfigureMockMvc` | same package, `...webmvc.test.autoconfigure` |
| `@MockitoBean` | `org.springframework.test.context.bean.override.mockito.MockitoBean` |
| Testcontainers Postgres | `org.testcontainers.postgresql.PostgreSQLContainer` |
| Testcontainers artifacts | `testcontainers-junit-jupiter`, `testcontainers-postgresql` |
| Jackson | version 3, new package names, so I used plain JSON strings in tests |
 
---
 
## Part 11 - user-service: registration, login, JWT
 
### New module, own database
 
Each service owns its data, so `user-service` gets its own Postgres (the second compose entry above): container `shopstream-postgres-user`, database `user_db`, host port **5433**.
 
Its `application.yml` is the same shape as catalog's, with port **8082** and the datasource pointing at `jdbc:postgresql://localhost:5433/user_db`, plus:
 
````yaml
app:
  jwt:
    secret: ${JWT_SECRET:local-dev-secret-change-me-at-least-32-bytes-long}
    expiry-minutes: 60
````
 
`${NAME:default}` means "use the environment variable if set, otherwise this default". HS256 needs a key of at least 32 bytes. The default is for local use only, a real secret never goes in git.
 
### Dependencies worth noting
 
On top of the same set as catalog (web, actuator, data-jpa, validation, flyway trio, postgres driver):
 
- `spring-boot-starter-security`
- `spring-boot-starter-oauth2-resource-server` for the Nimbus JOSE library that creates and verifies tokens. Compile scope, **not** test, because the login code in `src/main` uses it.
- Test scope: `org.springframework.security:spring-security-test` (its groupId is `org.springframework.security`, not `org.springframework.boot`), `spring-boot-starter-webmvc-test`, `spring-boot-starter-security-test`, and the Testcontainers trio.
 
### Migration
 
`user-service/src/main/resources/db/migration/V1__create_users_table.sql`
 
````sql
CREATE TABLE users (
    id BIGSERIAL PRIMARY KEY,
    email VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    role VARCHAR(30) NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL
);
````
 
The table is `users` because `user` is a reserved word in Postgres. The column is `password_hash` because I never store a password, only a hash. The `UNIQUE` on email is enforced by the database, where no race condition can bypass it. The entity maps `passwordHash` with `@Column(name = "password_hash")`, because Hibernate won't guess the underscore. `UserRepository` has `findByEmail` and `existsByEmail`, and Spring Data builds the queries from the method names.
 
### Registration
 
````mermaid
flowchart TD
    R["POST /api/auth/register"] --> V{"Valid body?"}
    V -- no --> E400["400 with errors map"]
    V -- yes --> N["Trim and lower-case the email"]
    N --> X{"Email already exists?"}
    X -- yes --> E409["409 Conflict"]
    X -- no --> H["BCrypt hash the password"]
    H --> S["Save user, role ROLE_USER"]
    S --> OK["201 with id, email, role,<br/>createdAt - never the hash"]
````
 
Some decisions behind it:
 
- **BCrypt** is slow and salted on purpose. You can't decrypt it, you can only hash a candidate and compare. The password is capped at 72 characters, since BCrypt only uses the first 72 bytes.
- The `PasswordEncoder` bean is the **interface**, so the service never creates `BCryptPasswordEncoder` itself.
- Email is normalized (trim, lower-case) before the existence check. Otherwise `A@x.com` and `a@x.com` become two accounts.
- The code check for duplicates can lose a race between two simultaneous requests. The database `UNIQUE` constraint is the real guarantee, and catching `DataIntegrityViolationException` covers that case.
- `UserResponse` has no password field at all.
 
### Security config
 
````java
@Configuration
public class SecurityConfig {
 
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/api/auth/**", "/actuator/health").permitAll()
                .anyRequest().authenticated())
            .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()));
        return http.build();
    }
 
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
````
 
Spring Security locks every endpoint the moment it's on the classpath, so before this config even a correct register call returned 401. CSRF is disabled because the API is stateless and token-based, not cookie-based. `build()` throws a checked exception, hence `throws Exception`. `/api/auth/*` only matches one path segment, `/**` matches all of them.

The `oauth2ResourceServer` line came later, while I was securing inventory-service. Without it nothing in user-service reads the `Authorization` header, so any endpoint outside `/api/auth/**` would reject even a valid token. Nobody noticed at first because register and login are both under `permitAll()`. With the line in place, a filter takes the Bearer token, hands it to the `JwtDecoder` bean below, and marks the request as authenticated when it checks out.
 
### JWT: how it works here
 
A JWT has three dot-separated parts: header, payload, signature. The payload is only Base64-encoded, **not encrypted**, so anyone can read it and nothing secret goes in it. What anyone can't do is change it without breaking the signature.
 
````mermaid
sequenceDiagram
    participant C as Client
    participant A as AuthController
    participant S as AuthService
    participant DB as users table
    participant T as TokenService
 
    C->>A: POST /api/auth/login (email, password)
    A->>S: login(request)
    S->>DB: findByEmail (normalized)
    DB-->>S: user or nothing
    S->>S: BCrypt matches against stored hash<br/>(or a dummy hash if no user)
    alt wrong password or unknown email
        S-->>A: InvalidCredentialsException
        A-->>C: 401 same generic body
    else match
        S->>T: generateToken(user)
        T-->>S: signed HS256 JWT
        S-->>A: TokenResponse
        A-->>C: 200 accessToken, Bearer, expiresInSeconds
    end
````
 
`JwtConfig` creates two beans from the same secret:
 
````java
@Configuration
public class JwtConfig {
 
    @Bean
    public JwtEncoder jwtEncoder(@Value("${app.jwt.secret}") String secret) {
        SecretKeySpec key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }
 
    @Bean
    public JwtDecoder jwtDecoder(@Value("${app.jwt.secret}") String secret) {
        SecretKeySpec key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        return NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
    }
}
````
 
The encoder signs tokens at login. The decoder verifies them: signature and expiry. The resource-server filter in `SecurityConfig` uses it for every protected request, and the integration test uses it to read a real token. inventory-service builds its own decoder from the same secret (Part 12). HS256 is symmetric, so the same key signs and verifies. That's simple, but any service holding the key could also forge tokens, which is why I'll look at RS256 (private key signs, public key verifies) when the gateway arrives.
 
`TokenService` builds the claims and signs them:
 
````java
public String generateToken(User user) {
    Instant now = Instant.now();
    JwtClaimsSet claims = JwtClaimsSet.builder()
            .issuer("shopstream-user-service")
            .issuedAt(now)
            .expiresAt(now.plus(expiryMinutes, ChronoUnit.MINUTES))
            .subject(user.getEmail())
            .claim("roles", List.of(user.getRole()))
            .build();
    return jwtEncoder.encode(JwtEncoderParameters.from(
            JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
}
````
 
### Login details that are easy to get wrong
 
````java
@Transactional(readOnly = true)
public TokenResponse login(LoginRequest request) {
    String email = request.email().trim().toLowerCase();
    User user = userRepository.findByEmail(email).orElse(null);
    String hash = (user != null) ? user.getPasswordHash() : dummyHash;
    boolean ok = passwordEncoder.matches(request.password(), hash);
    if (user == null || !ok) {
        throw new InvalidCredentialsException();
    }
    return new TokenResponse(tokenService.generateToken(user), "Bearer", tokenService.expirySeconds());
}
````
 
- **One generic 401** for both "unknown email" and "wrong password". If the messages differed, an attacker could discover which emails are registered.
- **The dummy hash** (generated once in the constructor with `passwordEncoder.encode(...)`) makes the unknown-email path do the same slow BCrypt work. Otherwise the response time leaks whether the email exists.
- **`orElse(null)`**, not `orElseThrow`. I originally wrote `orElseThrow` followed by a null check, which made the dummy-hash branch dead code.
- The class needs `@Service`, and the controller method needs `@Valid`, otherwise a missing email becomes a `NullPointerException` instead of a 400.
- `matches(raw, hash)`: raw password first, stored hash second.
 
### Checking a token
 
I pasted a real token into jwt.io. The header decoded to `{"alg":"HS256"}`, the payload showed issuer, subject (the email), `roles: ["ROLE_USER"]`, `iat` and `exp` 3600 seconds apart, and the signature verified with my secret. Changing a single character of the secret, or editing the payload, made verification fail. That's the whole point of the signature.
 
### Tests for user-service
 
- `AuthServiceTest` and `UserServiceTest` (Mockito): correct token on a match, normalization, wrong password, unknown email, the hashed password (not the raw one) reaching `saveAndFlush`, duplicate email never saved.
- `AuthControllerTest` (`@WebMvcTest` plus `@Import(SecurityConfig.class)`): 201 with no password fields, 409, 400, login 200, 401, 400 on an empty body. Without the import I'd be testing Spring's default lockdown rather than my own rules.
- `AuthIntegrationTest` (Testcontainers): register, login, decode the token with the real `JwtDecoder`, and check subject, roles and issuer. Also a duplicate email in different case returning 409, and the two 401 bodies being exactly identical. Each test uses its own email since they share one container.
 
---
 
## Part 12 - inventory-service: stock, reservations, and checking JWTs

### What it does

inventory-service knows how many units of each product are available, and lets an order hold some of them. The order saga (Part 14) calls it: reserve stock when an order is placed, release it if payment fails. Two rules shape everything:

- **Stock must never go negative**, even when two orders grab the last unit at the same moment.
- **Reserve and release must be idempotent.** In a distributed system a caller retries when it doesn't get an answer, so the same request can arrive twice. Reserving twice must not take stock twice, and releasing twice must not give it back twice.

### New module, own database

Same recipe as user-service: `inventory-service` added to the parent's `<modules>`, its own Postgres container (`shopstream-postgres-inventory`, database `inventory_db`, host port **5434**, the third compose entry in Part 6), and the app on port **8083**. The pom has the same set as user-service, including `spring-boot-starter-security` and `spring-boot-starter-oauth2-resource-server`.

### Migration

`inventory-service/src/main/resources/db/migration/V1__create_inventory_tables.sql`

````sql
CREATE TABLE stock_item(
    product_id BIGINT PRIMARY KEY,
    available_quantity INT NOT NULL CHECK (available_quantity >= 0),
    version BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE reservation(
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    quantity INT NOT NULL CHECK (quantity > 0),
    status VARCHAR(20) NOT NULL DEFAULT 'RESERVED' CHECK (status IN ('RESERVED', 'RELEASED')),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL,
    UNIQUE (order_id, product_id)
);
````

- **`product_id` is the primary key** of `stock_item`. One row per product, and the id comes from catalog, so it isn't generated here.
- **No foreign key to catalog's `product` table.** It lives in another service's database, and a database can't point into another one. Keeping the ids consistent is the services' job.
- **`CHECK (available_quantity >= 0)`** is the last line of defence. Even if my code had a bug, Postgres would refuse a negative stock level.
- **`UNIQUE (order_id, product_id)`** is what makes reserve idempotent at the database level: one order can hold one reservation per product, full stop.
- **`version`** is for optimistic locking, explained next.

### Entities

- `StockItem`: `@Id Long productId`, `Integer quantity` mapped with `@Column(name = "available_quantity")`, and `@Version Long version`.
- `Reservation`: `@Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id`, `Long orderId`, `Long productId`, `Integer quantity`, a `ReservationStatus` enum (`RESERVED`, `RELEASED`) stored with `@Enumerated(EnumType.STRING)`, and `createdAt` filled by the database with `@Generated(event = EventType.INSERT)`.

Wrapper types (`Long`, `Integer`) everywhere in entities and DTOs. A primitive can't be null, so a missing value silently becomes `0` instead of failing loudly.

### Optimistic locking with `@Version`

Two requests read the same stock row (say 1 unit left), both decide there's enough, both subtract. Without protection the second write overwrites the first and I've sold the same unit twice.

With `@Version`, Hibernate adds the version to every update: `UPDATE stock_item SET available_quantity = ?, version = version + 1 WHERE product_id = ? AND version = ?`. The first request wins and bumps the version. The second request's `WHERE` matches nothing, Hibernate notices zero rows changed and throws `OptimisticLockingFailureException`, which my handler turns into a 409. Nothing is locked while the requests run, so it's cheap when conflicts are rare. `reserve` and `release` try again before giving up with that 409; see [Part 15](#part-15---when-a-service-is-slow-or-down).

### Service

````java
@Transactional
@Retryable(includes = OptimisticLockingFailureException.class, maxRetries = 10, delay = 20, jitter = 20)
public ReservationResponse reserve(Long orderId, Long productId, int quantity) {
    Optional<Reservation> existing = reservationRepository.findByOrderIdAndProductId(orderId, productId);
    if (existing.isPresent()) {
        return toReservationResponse(existing.get());       // retry: answer again, change nothing
    }
    StockItem stock = stockItemRepository.findById(productId)
            .orElseThrow(() -> new StockNotFoundException(productId));
    if (stock.getQuantity() < quantity) {
        throw new InsufficientStockException(productId, quantity, stock.getQuantity());
    }
    stock.setQuantity(stock.getQuantity() - quantity);
    stockItemRepository.saveAndFlush(stock);

    Reservation reservation = new Reservation();
    reservation.setOrderId(orderId);
    reservation.setProductId(productId);
    reservation.setQuantity(quantity);
    reservation.setStatus(ReservationStatus.RESERVED);
    return toReservationResponse(reservationRepository.saveAndFlush(reservation));
}

@Transactional
@Retryable(includes = OptimisticLockingFailureException.class, maxRetries = 10, delay = 20, jitter = 20)
public void release(Long orderId, Long productId) {
    Reservation reservation = reservationRepository.findByOrderIdAndProductId(orderId, productId)
            .orElseThrow(() -> new ReservationNotFoundException(orderId, productId));
    if (reservation.getStatus() == ReservationStatus.RELEASED) {
        return;                                               // already given back once
    }
    StockItem stock = stockItemRepository.findById(productId)
            .orElseThrow(() -> new StockNotFoundException(productId));
    stock.setQuantity(stock.getQuantity() + reservation.getQuantity());
    stockItemRepository.saveAndFlush(stock);

    reservation.setStatus(ReservationStatus.RELEASED);
    reservationRepository.saveAndFlush(reservation);
}
````

- Everything in one `@Transactional` method, so the stock change and the reservation row are saved together or not at all.
- The existing-reservation check comes **first**. A retried reserve returns the original reservation without touching stock.
- If two copies of the same reserve slip past that check at the same time, the `UNIQUE` constraint rejects the second insert, and the whole transaction (including its stock change) rolls back.
- `release` adds the reserved quantity back **onto** the current stock. It never overwrites the reservation's own quantity.
- `setStock` (for the PUT) loads the existing row or creates a new `StockItem`, then sets the quantity.
- The response mapper copies `status` and `createdAt` from the entity. It doesn't invent them.

### Endpoints

| Method | Path | Body | Success |
|---|---|---|---|
| `PUT` | `/api/inventory/{productId}` | `{"quantity": 10}` | 200 with the stock |
| `POST` | `/api/inventory/reservations` | `{"orderId": 1, "productId": 1, "quantity": 2}` | 201 with the reservation |
| `DELETE` | `/api/inventory/reservations/{orderId}/{productId}` | none | 204 |

The request records carry the validation, and the controller uses `@Valid @RequestBody`:

````java
public record StockRequest(@NotNull @Positive Integer quantity) {}
public record ReservationRequest(@NotNull Long orderId, @NotNull Long productId, @NotNull @Positive Integer quantity) {}
````

`@Valid` on its own does nothing. It only runs the annotations that exist on the record, and my first version had none, so a negative quantity got all the way to the database. The product id for the PUT comes from the path only, so `StockRequest` doesn't carry it a second time.

### Errors

Same `ProblemDetail` style as the other services, in `GlobalExceptionHandler`:

| Exception | Status | When |
|---|---|---|
| `MethodArgumentNotValidException` | 400 with an `errors` map | missing or non-positive fields |
| `StockNotFoundException` | 404 | no stock row for that product |
| `ReservationNotFoundException` | 404 | releasing something never reserved |
| `InsufficientStockException` | 409 | asking for more than is available |
| `OptimisticLockingFailureException` | 409 | someone else changed the stock first, and the retries ran out |
| `DataIntegrityViolationException` | 409 | a database constraint said no (e.g. the `UNIQUE` pair) |

### Security: inventory only checks tokens

user-service **issues** tokens. inventory-service never logs anyone in. It only **verifies** the token on each request. In Spring's terms it's an OAuth2 **resource server**.

HS256 uses one shared secret, so inventory needs the exact same secret as user-service. Its `application.yml` gets:

````yaml
app:
  jwt:
    secret: ${JWT_SECRET:local-dev-secret-change-me-at-least-32-bytes-long}
````

Setting `JWT_SECRET` once in the shell changes it for both services together. If the two ever differ, every request gets a 401 for a bad signature.

`config/AuthnConfig.java` builds only a decoder, since inventory never signs anything:

````java
@Configuration
public class AuthnConfig {

    @Bean
    public JwtDecoder jwtDecoder(@Value("${app.jwt.secret}") String secret) {
        SecretKeySpec secretKey = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(secretKey).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer("shopstream-user-service"));
        return decoder;
    }
}
````

The default validators only check the time claims (expired, not yet valid). `createDefaultWithIssuer` keeps those and adds one more: `iss` must be exactly the string `TokenService` writes. So a correctly signed token from anywhere else is still rejected.

`config/SecurityConfig.java`:

````java
@Bean
public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
    http
        .csrf(csrf -> csrf.disable())
        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(auth -> auth
            .requestMatchers("/api/auth/**", "/actuator/health").permitAll()
            .anyRequest().authenticated())
        .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()));
    return http.build();
}
````

- No CSRF and no session: clients send a header token, not a cookie, and every request carries its own proof.
- Only the health check is really public. (`/api/auth/**` came over from user-service's config; inventory has no such endpoints, so it matches nothing.) All three inventory endpoints need a token.
- `oauth2ResourceServer(...jwt...)` adds the filter that reads `Authorization: Bearer <token>`, passes it to my `JwtDecoder`, and returns 401 with a `WWW-Authenticate` header (saying what failed) if it doesn't check out.
- No `PasswordEncoder`, because inventory never sees a password.
- The `roles` claim (`["ROLE_USER"]`) rides along in the token but isn't used yet. By default Spring only maps `scope` to permissions. When an admin-only rule arrives (say, only admins set stock), I'll add a `JwtAuthenticationConverter` that reads `roles` with no extra prefix.

### Trying it with curl

Both services have to run: user-service to hand out the token, inventory-service to check it.

````
mvn spring-boot:run -pl user-service
mvn spring-boot:run -pl inventory-service
````

Then, in a third terminal:

````
curl -s -X POST localhost:8082/api/auth/register -H 'Content-Type: application/json' -d '{"email":"test@shopstream.dev","password":"password123"}'

TOKEN=$(curl -s -X POST localhost:8082/api/auth/login -H 'Content-Type: application/json' -d '{"email":"test@shopstream.dev","password":"password123"}' | sed -E 's/.*"accessToken":"([^"]+)".*/\1/')

# no token: 401
curl -i -X PUT localhost:8083/api/inventory/1 -H 'Content-Type: application/json' -d '{"quantity":10}'

# with the token: 200
curl -i -X PUT localhost:8083/api/inventory/1 -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' -d '{"quantity":10}'
````

### Checking the business rules with curl

With `TOKEN` set, I used product 100 and watched the table in psql between calls:

````
docker exec shopstream-postgres-inventory psql -U shopstream -d inventory_db -c "select product_id, available_quantity, version from stock_item where product_id = 100;" -c "select id, order_id, quantity, status from reservation where product_id = 100;"
````

- Stock set to 5, then the same reserve (order 1001, quantity 2) sent twice: both 201 with the **same id**, stock 3, one row.
- Reserve 10 for order 1002: 409 "Insufficient Stock", stock still 3, no row.
- The same release sent twice: both 204, stock back to **5** (not 7), status `RELEASED`.
- Negative or missing quantity: 400 with the `errors` map.

Re-running the script needs new order ids. Order 1001 is now `RELEASED`, so reserving it again just returns that reservation without touching stock. That's idempotency doing its job, not a bug.

### Tests: four layers, 31 in total

````
mvn clean test -pl inventory-service
````

Each layer proves something the one before it can't.

**1. `InventoryServiceTest` (Mockito, 10 tests).** Pure logic, no Spring, no database. `@Mock` both repositories, `@InjectMocks InventoryService`.

- `saveAndFlush` on a mock returns `null`, and the service uses its result, so it's stubbed to hand back what it was given: `when(repo.saveAndFlush(any(Reservation.class))).thenAnswer(inv -> inv.getArgument(0))`.
- Stub with `any(...)` when the **service** creates the argument (`new Reservation()` inside the method). Stubbing with an object built in the test never matches, because `StockItem` doesn't override `equals`, and strict stubs fail with `PotentialStubbingProblem`.
- `MockitoExtension` also fails a test that stubs something it never calls (`UnnecessaryStubbingException`). Only stub the path the test actually takes.
- The stock object returned by a stub is changed in place, so the test just checks its own variable. A reservation created inside the service is grabbed with an `ArgumentCaptor`.
- Cases: create and update stock; reserve success, idempotent repeat (`verifyNoInteractions(stockItemRepository)`), insufficient stock, the exact-amount boundary (catches `<` turning into `<=`), unknown product; release success (quantity still 2, guarding the old bug), already released, unknown reservation.

**2. `InventoryControllerTest` (`@WebMvcTest`, 9 tests).** HTTP status codes, JSON, validation and exception mapping, with the service mocked by `@MockitoBean`.

- `@Import({SecurityConfig.class, AuthnConfig.class})`. The slice only loads the web layer, and `oauth2ResourceServer` needs the `JwtDecoder` bean from `AuthnConfig`.
- `.with(jwt())` from `spring-security-test` puts an authenticated user on the request and skips the decoder. Leaving it off is how the 401 test works.
- `release` returns `void`, so throwing from it is `doThrow(...).when(service).release(1L, 10L)`. `when(...)` can't wrap a void call.

**3. `InventoryIntegrationTest` (Testcontainers, 8 tests).** The whole app against a real Postgres 16: Flyway, Hibernate, the constraints and the real JWT check.

- No `jwt()` shortcut here. A helper signs real tokens the same way `TokenService` does, so the decoder checks signature, expiry and issuer for real. A token signed with another secret gets 401, and so does one with the wrong issuer.
- The curl scenarios above, automated, plus `createdAt` coming back filled (proof that `@Generated` works).
- Saving through the repositories directly, past the service's checks, shows the database is the real safety net: a second reservation for the same order and product throws `DataIntegrityViolationException` (the `UNIQUE`), and so does negative stock (the `CHECK`).
- Reading the same stock row twice, saving one copy, then saving the stale one throws `OptimisticLockingFailureException`. That's `@Version` working.
- All tests share one container, so each uses its own product and order ids.

**4. `InventoryConcurrencyTest` (Testcontainers, 4 tests).** Ten threads, ten different orders, each asking for one unit at the same instant.

- Two `CountDownLatch`es line them up: every thread counts down `ready` and waits on `go`, then the main thread opens `go`. Without that, the first thread often finishes before the last one starts and nothing actually races.
- Each thread calls the `InventoryService` bean, so each runs in its own transaction, just like real concurrent requests.
- Every outcome is counted: success, lost on the version check, found the stock already gone, or anything else (must be zero).
- **Last unit:** stock 1. Exactly one thread wins, stock ends at 0, one reservation row.
- **Stock 5:** the assertion is an invariant, `remaining stock + reserved units = 5`, not "exactly 5 succeed".

- **Stock 10, ten threads:** everyone succeeds.
- **Stock 5, ten threads:** all 5 are sold, and the other five are told it's out of stock.

The stock-of-5 invariant test taught me the most. With optimistic locking alone, a request can fail **even though stock is left**: several threads read version 0, one wins, the rest throw. Safe, because nothing is oversold, but a customer gets a 409 they didn't deserve. The last two tests were added with the fix, a retry, and they fail without it. That story is in [Part 15](#part-15---when-a-service-is-slow-or-down).

The other standard fix is a single conditional update: `UPDATE stock_item SET available_quantity = available_quantity - ? WHERE product_id = ? AND available_quantity >= ?`. One row updated means you got the units, zero means you didn't, and there's no read-then-write gap to conflict on.

---

## Part 13 - payment-service: charging once, refunding once

### What it does

payment-service decides whether an order gets paid. The payments are simulated: there's no real card or bank, just a rule that anything above 10,000.00 is declined, so I can trigger a failure whenever I want one. The order saga (Part 14) calls it after stock is reserved, and undoes the reservation if the payment is declined.

- **An order is charged at most once.** A caller that times out will retry, and the retry must not take the money again.
- **Refunding twice must not refund twice.** Same reason.

### New module, own database

Same recipe again: `payment-service` in the parent's `<modules>`, its own container (`shopstream-postgres-payment`, database `payment_db`, host port **5435**), and the app on port **8084**. The pom and both config classes (`AuthnConfig`, `SecurityConfig`) are the same as inventory's, so it's also a resource server that only checks tokens.

### Migration

`payment-service/src/main/resources/db/migration/V1__create_payment_table.sql`

````sql
CREATE TABLE payment(
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL UNIQUE,
    amount NUMERIC(10,2) NOT NULL CHECK (amount > 0),
    status VARCHAR(20) NOT NULL CHECK (status IN ('COMPLETED', 'DECLINED', 'REFUNDED')),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL
);
````

`UNIQUE` on `order_id` is the real guarantee behind "charged once". If two charges for the same order arrive at the same moment and both get past the check in Java, Postgres rejects the second insert.

### Money is `BigDecimal`, and `BigDecimal` has traps

`double` can't store most decimal fractions exactly, so money is `BigDecimal` in Java and `NUMERIC(10,2)` in Postgres. What I had to learn:

- **Compare with `compareTo`.** `!=` compares references, `>` doesn't compile, and `equals` says `499.0` and `499.00` are different because the number of decimals differs. `compareTo` looks only at the value.
- **Create it from a String.** `new BigDecimal(10000.01)` is really `10000.01000000000021827...`, because it was a `double` first. `new BigDecimal("10000.01")` is exact.
- **Limit the decimals on the way in.** Postgres would quietly round `10.999` to `11.00`. Then a retry with `10.999` wouldn't match the stored amount, and would look like a different charge. `@Digits` rejects it with a 400 instead.

### Service

````java
private static final BigDecimal LIMIT = new BigDecimal("10000.00");

@Transactional
public PaymentResponse charge(Long orderId, BigDecimal amount) {
    Optional<Payment> existing = repository.findByOrderId(orderId);
    if (existing.isPresent()) {
        if (existing.get().getAmount().compareTo(amount) != 0) {
            throw new PaymentAmountMismatchException(orderId);
        }
        return toResponse(existing.get());                    // retry: answer again, charge nothing
    }
    Payment payment = new Payment();
    payment.setOrderId(orderId);
    payment.setAmount(amount);
    payment.setStatus(amount.compareTo(LIMIT) > 0 ? PaymentStatus.DECLINED : PaymentStatus.COMPLETED);
    return toResponse(repository.saveAndFlush(payment));
}
````

- **Same order, same amount** is a retry, so it returns the original payment.
- **Same order, different amount** is a bug in the caller, not a retry. Returning the old payment would hide it, so it's a 409.
- **`refund`** depends on the current status: `COMPLETED` becomes `REFUNDED`, `REFUNDED` is returned as it is, and `DECLINED` is a 409, because no money was ever taken.

### Endpoints

| Method | Path | Body | Success |
|---|---|---|---|
| `POST` | `/api/payments` | `{"orderId": 2001, "amount": 499.00}` | 201 with the payment |
| `GET` | `/api/payments/{orderId}` | none | 200 with the payment |
| `POST` | `/api/payments/{orderId}/refund` | none | 200 with the payment |

- **A declined payment is still a 201.** The request worked and a payment record was created; its answer just happens to be "no". The caller reads `status`.
- **Refund is a POST, never a GET.** Browsers, caches and proxies are free to repeat a GET, so a GET must never change anything.

````java
public record PaymentRequest(@NotNull Long orderId,
        @NotNull @Positive @Digits(integer = 8, fraction = 2) BigDecimal amount) {}
````

### Errors

| Exception | Status | When |
|---|---|---|
| `MethodArgumentNotValidException` | 400 with an `errors` map | missing or non-positive amount, more than two decimals |
| `PaymentNotFoundException` | 404 | no payment for that order |
| `PaymentAmountMismatchException` | 409 | the order was already charged a different amount |
| `PaymentNotRefundableException` | 409 | refunding a declined payment |
| `OptimisticLockingFailureException` | 409 | someone else changed the payment first |
| `DataIntegrityViolationException` | 409 | a database constraint said no |

The 404 matters more than it looks. If order-service times out while charging, it could ask `GET /api/payments/{orderId}`, and a 404 means "no payment exists, safe to charge". I had the 404 and 409 swapped at first, which would have told it exactly the wrong thing.

### Checking it with curl

With `TOKEN` set as in Part 12:

````
# charge: 201 COMPLETED. Send it again with 499.0: same id. With 500.00: 409
curl -i -X POST localhost:8084/api/payments -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' -d '{"orderId":2001,"amount":499.00}'

# just over the limit: 201 DECLINED
curl -i -X POST localhost:8084/api/payments -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' -d '{"orderId":2003,"amount":10000.01}'

# read it back: 200
curl -i localhost:8084/api/payments/2001 -H "Authorization: Bearer $TOKEN"

# refund: 200 REFUNDED, and the same again if repeated. On 2003: 409
curl -i -X POST localhost:8084/api/payments/2001/refund -H "Authorization: Bearer $TOKEN"
````

After two refunds, the row for order 2001 was at `version` 1, not 2. Hibernate raises the version on every update, so that's proof the second refund wrote nothing.

### Tests: three layers, 30 in total

````
mvn clean test -pl payment-service
````

**1. `PaymentServiceTest` (Mockito, 11 tests).** Every branch of the service.

- Both sides of the limit: `10000.00` completes and `10000.01` is declined, which catches `>` turning into `>=`.
- The retry sends `499.0` against a stored `499.00`, which catches `compareTo` turning into `equals`.
- `verify(repository, never()).saveAndFlush(...)` wherever nothing should be saved: a retry, a mismatch, a repeated or declined refund.

**2. `PaymentControllerTest` (`@WebMvcTest`, 12 tests).** Paths, status codes, JSON, validation and the 401, with the service mocked.

At first this layer felt pointless: I tell the mock to throw, then check for an error. But the exception is the input. What's being tested is everything around it: security, URL mapping, validation and the exception handler. To check, I put my old bugs back one at a time:

| Bug put back | Controller tests | Service tests |
|---|---|---|
| 404 and 409 swapped in the handler | 4 fail | all pass |
| `@RequestParam` instead of `@PathVariable` | 5 fail | all pass |
| `@Valid` removed | 3 fail | all pass |

**3. `PaymentIntegrationTest` (Testcontainers, 7 tests).** The whole app, a real Postgres and real signed tokens.

- Charge, retry, get and refund twice, then the row itself is checked, including `version` 1.
- Saving straight through the repository proves the constraints: a second payment for the same order and a negative amount are both rejected. The tests check the constraint's **name** in the message (`payment_order_id_key`, `payment_amount_check`), because `DataIntegrityViolationException` covers every constraint and could be thrown for the wrong one.
- Tokens with the wrong secret or the wrong issuer get a 401, and no payment is saved.

There's no concurrency test this time. In inventory, many orders compete for one stock row. Here each row belongs to a single order, and the `UNIQUE` constraint settles the only race there is.

---

## Part 14 - order-service: the saga

### What it does

order-service takes an order and gets the other three services to agree on it: catalog for the price, inventory for the stock, payment for the money. Each of them has its own database, so no single `@Transactional` can cover all of it.

A **saga** is the way around that. The work is split into small steps, each saved on its own, and each step has an undo:

| Step | Undo |
|---|---|
| Save the order as `PENDING` | Mark it `CANCELLED` |
| Reserve stock for every item | Release it |
| Charge the total | Refund it (not needed yet, because charging is the last step) |

The undo steps are called **compensating actions**. order-service is in charge and calls the others in order, which is the **orchestration** style. In the other style, **choreography**, nobody is in charge and each service reacts to events.

Every call, class by class, is drawn in [docs/REQUEST-FLOWS.md](docs/REQUEST-FLOWS.md).

### New module, own database

Same recipe: `order-service` in the parent's `<modules>`, its own container (`shopstream-postgres-order`, database `order_db`, host port **5436**), and the app on port **8085**. It only checks tokens, like inventory and payment. Its `application.yml` also holds the addresses of the services it calls:

````yaml
app:
  clients:
    catalog-url: http://localhost:8081
    inventory-url: http://localhost:8083
    payment-url: http://localhost:8084
````

### Migration

`order-service/src/main/resources/db/migration/V1__create_order_tables.sql`

````sql
CREATE TABLE orders(
    id BIGSERIAL PRIMARY KEY,
    customer_email VARCHAR(255) NOT NULL,
    status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING', 'CONFIRMED', 'CANCELLED')),
    total_amount NUMERIC(10,2) NOT NULL CHECK (total_amount > 0),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL 
);

CREATE TABLE order_item(
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL REFERENCES orders(id),
    product_id BIGINT NOT NULL,
    quantity INT NOT NULL CHECK (quantity > 0),
    unit_price NUMERIC(10,2) NOT NULL,
    UNIQUE (order_id, product_id)
);
````

- The table is `orders`, because `ORDER` is a reserved word in SQL.
- `order_item.order_id` is a real foreign key, since both tables live in the same database. `product_id` isn't, because products live in catalog's database.
- `unit_price` is copied from catalog when the order is placed. If the price changes tomorrow, old orders must not.

`V2__orders_created_at_with_time_zone.sql` came later, because every `createdAt` was 5½ hours in the future:

````sql
ALTER TABLE orders ALTER COLUMN created_at TYPE TIMESTAMPTZ;
````

`TIMESTAMP` stores a clock reading with no time zone. Postgres wrote the time in Hyderabad, and Hibernate read it back as UTC. `TIMESTAMPTZ` stores an exact moment. It matters here because `settle` (Part 15) depends on how old an order is.

### Entities: one order, many items

- `OrderItem` holds the foreign key, so it's the **owning side** of the relationship. `Order.items` is `mappedBy = "order"`.
- `addItem` sets both sides. Adding to the list alone leaves `order_id` null and the insert fails.
- `cascade = CascadeType.ALL` means one `save(order)` stores the items too.
- Items are loaded lazily, so reading them needs an open transaction. That's why `getById` is `@Transactional(readOnly = true)`. `settle` can't have a transaction, because it makes an HTTP call, so the repository method has `@EntityGraph(attributePaths = "items")`, which loads the order and its items together.

### Calling other services: `RestClient`

`config/RestClientConfig` builds one `RestClient` per service. Spring picks the right one by the constructor parameter's name (`catalogRestClient`, `inventoryRestClient`, `paymentRestClient`). Two timeouts matter:

- **Connect, 2 seconds:** how long to wait to reach the service.
- **Read, 5 seconds:** how long to wait for its answer.

Each client turns HTTP into something the saga can decide on. There are only three kinds of answer:

| Answer | Example | What the client does |
|---|---|---|
| Yes | 200, 201 | returns the response record |
| No | 404, 409 | throws a specific exception, like `StockUnavailableException` |
| Don't know | timeout, 500, service down | throws `RemoteServiceException` |

A declined payment is a 201, so it's an answer and not an exception. Releasing something that was never reserved gives a 404, and the client ignores it, which makes release safe to call at any time.

### The saga

`OrderService.placeOrder`, shortened:

````java
order = orderRepository.save(order);                       // PENDING, before anything else happens

List<OrderItem> attempted = new ArrayList<>();
try {
    for (OrderItem item : order.getItems()) {
        attempted.add(item);                               // first add, then reserve
        inventoryClient.reserveStock(toReservationRequest(order, item), token);
    }
} catch (StockUnavailableException | RemoteServiceException ex) {
    releaseAll(order.getId(), attempted, token);
    order.setStatus(OrderStatus.CANCELLED);
    order = orderRepository.save(order);
    return toResponse(order);                              // without this, a cancelled order gets charged
}

try {
    PaymentResponse payment = paymentGateway.charge(paymentRequest, token);
    if (payment.status() == PaymentStatus.COMPLETED) {
        order.setStatus(OrderStatus.CONFIRMED);
    } else {
        releaseAll(order.getId(), attempted, token);
        order.setStatus(OrderStatus.CANCELLED);
    }
} catch (CallNotPermittedException ex) {                   // circuit breaker is open: the charge was never sent
    releaseAll(order.getId(), attempted, token);
    order.setStatus(OrderStatus.CANCELLED);
} catch (PaymentRejectedException | RemoteServiceException ex) {
    log.error("Payment result unknown for order {}, leaving it PENDING", order.getId(), ex);
}
order = orderRepository.save(order);
return toResponse(order);
````

- **No `@Transactional` on this method.** It would hold a database connection during slow HTTP calls, and a rollback would erase the order but not the charge. Each `save` is its own small transaction.
- **Add to the list before reserving.** If the call times out, the stock may have been reserved anyway, so that item has to be released too.
- **`releaseAll` has its `try/catch` inside the loop.** One failed release must not stop the others.
- **The two "don't know" cases end differently.** If reserving times out, cancelling is safe, because releasing does no harm. If charging times out, the customer may have paid, so the order stays `PENDING` and keeps its stock.
- **`paymentGateway` is the circuit breaker** around `PaymentClient`. It's explained in Part 15.

### Endpoints

| Method | Path | Body | Success |
|---|---|---|---|
| `POST` | `/api/orders` | `{"items": [{"productId": 1, "quantity": 2}]}` | 201 with the order |
| `GET` | `/api/orders/{id}` | none | 200 with the order |
| `POST` | `/api/orders/{id}/settle` | none | 200 with the order, changed or not (Part 15) |

- **The body has no price and no email.** The price comes from catalog and the email from the token. Otherwise anyone could set their own price or order as someone else.
- **A `CANCELLED` order is still a 201.** The order was created; its status says how it went.
- **Someone else's order is a 404.** The query looks for the id *and* the email. Ids are just 1, 2, 3, so without the email check any logged-in user could read every order. That bug has a name: IDOR (insecure direct object reference). A 403 would confirm that the order exists.

### Errors

| Exception | Status | When |
|---|---|---|
| `MethodArgumentNotValidException` | 400 with an `errors` map | no items, missing product id, non-positive quantity |
| `ProductNotFoundException` | 404 | catalog doesn't know the product; nothing is saved |
| `OrderNotFoundException` | 404 | no such order, or it belongs to someone else |
| `DataIntegrityViolationException` | 409 | the same product listed twice |
| `OptimisticLockingFailureException` | 409 | two requests settled the same order at once |
| `RemoteServiceException` | 503 | catalog can't be reached |

The 503 and data-conflict handlers also log the exception. The caller gets a short, safe message and the log gets the full cause.

### Trying it for real

Start all five services at once, with the containers already running:

````
mvn -T 5 spring-boot:run -pl catalog-service,user-service,inventory-service,payment-service,order-service
````

`-T 5` runs five modules in parallel. Without it, Maven starts the first one and never gets to the second. Then, with `TOKEN` set and two products in stock:

````
curl -s localhost:8085/api/orders -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' -d '{"items":[{"productId":1,"quantity":1},{"productId":2,"quantity":2}]}'
````

With 10 keyboards (2,500.00) and 10 mice (800.00) in stock, I placed three orders and looked in all three databases:

| Order | Reservations | Payment | Status |
|---|---|---|---|
| 1 keyboard, 2 mice | both `RESERVED` | 4,100.00 `COMPLETED` | `CONFIRMED` |
| 1 keyboard, 50 mice | keyboard `RELEASED` | no row at all | `CANCELLED` |
| 5 keyboards | `RELEASED` | 12,500.00 `DECLINED` | `CANCELLED` |

9 keyboards and 8 mice were left, so only the confirmed order used any stock.

### Tests: four layers, 77 in total

````
mvn clean test -pl order-service
````

**1. `OrderServiceTest` (Mockito, 20 tests).** The decisions in `placeOrder` and `settle`, with the repository, both clients and the payment gateway mocked.

- `verifyNoInteractions(paymentGateway)` proves a cancelled order is never charged.
- `thenAnswer` plays the database's part: it sets the id and returns the same order.
- `releaseStock` is `void`, so making it fail is `doThrow(...).when(...)`, not `when(...).thenThrow(...)`.

**2. `OrderControllerTest` (`@WebMvcTest`, 18 tests).** Status codes, validation, and that the email comes from the token even if the body contains another one.

**3. Client tests (`MockRestServiceServer`, 29 tests).** MockMvc in reverse: the client is real and the service it calls is fake. They check what is sent (URL, method, token, body) and what each answer turns into. `ClientRetryTest` counts the calls: a 500 followed by a success is 2 calls, a 500 every time is 3, and a clear no is 1.

**4. `OrderIntegrationTest` (Testcontainers, 10 tests).** The whole app with a real Postgres and real signed tokens; only the three clients are fake. One test looks around at the moment inventory is called and checks that the order is already saved and that no transaction is open. It fails if `placeOrder` ever gets `@Transactional`. Another settles an old order, and fails without `@EntityGraph`. No Mockito test can notice that, because its orders are plain objects with the items already there.

### What it can't do yet

- A release that still fails after its retries is only logged, so that stock stays reserved until someone fixes it.
- Someone has to call `settle`. A scheduled job would be better, but payment-service wants a token and a job has no logged-in customer.
- Only payment has a circuit breaker.

---

## Part 15 - When a service is slow or down

The saga in Part 14 is safe when something fails, but it gives up at the first problem. This part makes it try harder, and also stop trying when that's pointless. Three tools, for three different kinds of trouble:

| Trouble | Tool | What happens to the order |
|---|---|---|
| A short hiccup | Retry | Usually `CONFIRMED` on the next try |
| A long outage | Circuit breaker | `CANCELLED` straight away; nothing was charged |
| "Did the customer pay?" | `settle` | `PENDING` now, sorted out later |

### Retry

Spring Framework 7 has this built in, so there's no new dependency. `@EnableResilientMethods` goes on the application class and `@Retryable` on the method.

**In inventory-service**, `reserve` and `release` try again when they lose a version race:

````java
@Transactional
@Retryable(includes = OptimisticLockingFailureException.class, maxRetries = 10, delay = 20, jitter = 20)
````

The retry goes around the transaction, so every try reads the stock again in a fresh one. With 10 buyers at the same moment and 10 units in stock, 1 got through without the retry, and all 10 with it.

**In order-service**, every client method that calls another service has:

````java
@Retryable(includes = RemoteServiceException.class, maxRetries = 2, delay = 200, jitter = 100)
````

- **Only "don't know" is retried.** Out of stock is an answer, and asking again won't change it.
- **It's only safe because the other side is idempotent.** If the first charge went through and only the reply got lost, the second one returns the same payment.
- **`jitter`** adds a little randomness to the wait, so many callers don't all come back at the same instant.
- **It works through a proxy.** Calling the method from inside the same class, or on an object made with `new`, skips the retry.

### Circuit breaker

If payment-service is down for ten minutes, retrying makes it worse: every order waits for three failed calls. A circuit breaker counts failures and, after too many, stops calling for a while.

| State | What it does |
|---|---|
| Closed | Everything is normal, calls go through |
| Open | Calls are refused at once with `CallNotPermittedException` |
| Half-open | After the wait, a few test calls decide whether to close or open again |

This one is Resilience4j. The parent's `dependencyManagement` holds the version of `resilience4j-spring-boot4`, because `resilience4j-bom` 2.4.0 doesn't list the Boot 4 module. order-service adds that plus `spring-boot-starter-aspectj`, which makes the annotation work.

````yaml
resilience4j:
  circuitbreaker:
    instances:
      payment:
        sliding-window-size: 10
        minimum-number-of-calls: 5
        failure-rate-threshold: 50
        wait-duration-in-open-state: 30s
        permitted-number-of-calls-in-half-open-state: 2
        record-exceptions:
          - com.dprudhvi.shopstream.order.exception.RemoteServiceException
````

In words: look at the last 10 calls. Once there are at least 5, open if half or more failed. Wait 30 seconds, then let 2 test calls through.

**The breaker has to go around the retry.** That's why it has its own small class, `PaymentGateway`, which calls `PaymentClient`. With both annotations on the same method, Spring put the retry on the outside, and each try went through the breaker separately. Then the first two tries could be sent, the breaker could open, and the third be refused. The saga would see "never sent" and cancel an order the customer may have paid for. With the breaker outside, refused means that nothing was sent for that order, so cancelling is safe.

### Settling a `PENDING` order

`POST /api/orders/{id}/settle` asks payment-service what happened, using `GET /api/payments/{orderId}`:

| payment-service says | The order becomes |
|---|---|
| `COMPLETED` | `CONFIRMED` |
| `DECLINED` | `CANCELLED`, stock released |
| 404, no payment | `CANCELLED`, stock released |
| No answer, or the breaker is open | Stays `PENDING`; try again later |

- **Only orders older than 5 minutes.** A brand new order is also `PENDING` for a moment, before it's charged. Asking right then would give a 404, the order would be cancelled, and then the charge would go through.
- **An open breaker means the opposite here.** In `placeOrder` it's the *charge* that was never sent, so cancel. In `settle` it's only the *question* that was never sent, and the earlier charge may have gone through, so leave the order alone.

### Trying it for real

With all five services running, I stopped payment-service, placed orders, and started it again:

| What I did | Result |
|---|---|
| First orders with payment down | `PENDING`, about half a second each because of the retries |
| Orders after the breaker opened | `CANCELLED` in about 0.03 seconds |
| `settle` on an order that was never charged | `CANCELLED` |
| `settle` on an order with a payment | `CONFIRMED` |
| A new order after the 30 second wait | `CONFIRMED` |

At the end, the stock left plus the stock still reserved added up to the 100 I started with. Nothing was lost and nothing was sold twice.

To avoid waiting 5 minutes for `settle`, make an order older in the database:

````
docker exec shopstream-postgres-order psql -U shopstream -d order_db -c "UPDATE orders SET created_at = now() - interval '10 minutes' WHERE id = 5"
````

---

## Part 16 - Git, and the 53 MB jar I committed
 
I committed a build jar because `.gitignore` didn't exist at the repo root when I first committed. GitHub warned about a 53 MB file. The fix has two parts.
 
**Stop tracking it going forward** (adding to `.gitignore` doesn't affect files git already tracks):
 
````
git rm -r --cached catalog-service/target common/target
git add .gitignore
git commit -m "Add .gitignore and stop tracking target folders"
git push
````
 
**Remove it from history while keeping commits**, using `git filter-repo`:
 
````
cp -R <repo> ~/Desktop/shopstream-backup        # always back up first
brew install git-filter-repo
git filter-repo --path-regex '(^|/)target/' --invert-paths --force
git remote add origin <repo-url>               # filter-repo removes the remote on purpose
git push --force origin main
````
 
Don't use the orphan-branch trick (`git checkout --orphan`), it throws all the commit history away. Leaving the jar in history is harmless apart from clone size, but it's easier to clean while the history is short.
 
---
 
## Part 17 - The mistakes I made, and what fixed them
 
Keeping this as a table because I'll make these again.
 
| What I saw | What it actually was | Fix |
|---|---|---|
| `version is missing` for a starter | Wrong `groupId` (I'd put the artifactId in it) | Starters are `org.springframework.boot`; `spring-security-test` is `org.springframework.security` |
| Declared package doesn't match expected `main.java...` | VS Code didn't treat `src/main/java` as a source root | Open the root folder, clean the Java language server workspace, remove stray `.classpath` files |
| Folder named `yourname` | I copied a placeholder literally | Rename to match the real package (`dprudhvi`) |
| `cannot find symbol: SpringApplication` | Missing import | `org.springframework.boot.SpringApplication` |
| `annotation interface not applicable` | `@SpringBootApplication` on the method | Put it on the class |
| `Unable to access jarfile` | Version in jar name was `1.0-SNAPSHOT`, not `1.0.0-SNAPSHOT` | `ls target` and use the real name |
| `services.postgres.volumes must be a array` | Missing `- ` or wrong indentation | List items start with `- ` |
| Flyway did nothing | Boot 4 needs its own starter | Add `spring-boot-starter-flyway` |
| `product` table never appeared | `migration` was created as a **file**, not a folder | `rm` it, `mkdir -p` the folder, put the SQL inside |
| `NUMBER` / `DATETIME` in SQL | Oracle/MySQL types | `NUMERIC(10,2)` and `TIMESTAMP` |
| `createdAt` null after save | Hibernate doesn't read DB defaults back | `@Generated(event = EventType.INSERT)` |
| Update created a new row | `new Product()` has no id | Load the existing entity first, then change it |
| `Name for argument of type [Long] not specified` | Compiled without `-parameters`; I only imported the BOM, not Boot's parent POM | `<parameters>true</parameters>` on the compiler plugin, in the parent |
| `Not enough variable values available to expand 'id'` | `{id}` in a path with no value passed | Pass the id as the second argument |
| `Response header 'Location' expected:[]` | Wrong `endsWith` matcher import | `org.hamcrest.Matchers.endsWith` |
| `(END)` in psql | The output pager | `q`, or `\pset pager off` |
| Login 401 with a healthy row | Registered with a different password than I was testing | Delete the row, register again with a known password |
| NPE on `request.email()` | `@Valid` missing, or a broken curl body | Add `@Valid`, use a single-line curl |
| `No qualifying bean of type HttpSecurity` in a web slice test | Boot 4 slice didn't load security auto-config | Add `spring-boot-starter-security-test` |
| `Unable to convert claim 'iss' to URL` | `jwt.getIssuer()` returns a URL, mine is a plain string | `jwt.getClaimAsString("iss")` |
| 53 MB jar pushed to GitHub | No `.gitignore` at the root | See Part 16 |
| Releasing a reservation gave back the wrong amount | `release` overwrote the reservation's quantity instead of adding it to stock | `stock.setQuantity(stock.getQuantity() + reservation.getQuantity())` |
| Reservation id was never filled in | No generation strategy on the `@Id` | `@GeneratedValue(strategy = GenerationType.IDENTITY)` with a `Long` id, to match `BIGSERIAL` |
| PUT with a JSON body didn't bind | Bare `int quantity` parameter, no `@RequestBody` | A `StockRequest` record with `@Valid @RequestBody` |
| A released reservation came back as `RESERVED` with a fresh timestamp | The mapper hard-coded `RESERVED` and `Instant.now()` | Copy `getStatus()` and `getCreatedAt()` from the entity |
| Negative quantity reached the database and came back as 409 | `@Valid` on a record with no constraint annotations does nothing | `@NotNull @Positive Integer` on the request records |
| inventory-service had security on the classpath but no config | Spring's default lockdown would 401 every call | A stateless `SecurityFilterChain` with `oauth2ResourceServer(jwt)` |
| user-service couldn't accept tokens outside `/api/auth/**` | `JwtDecoder` bean existed but nothing used it | Add `.oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))` |
| `No qualifying bean of type JwtDecoder` in `AuthControllerTest` after that change | The `@WebMvcTest` slice imported `SecurityConfig` but not `JwtConfig`, and `oauth2ResourceServer` needs the decoder | `@Import({SecurityConfig.class, JwtConfig.class})` |
| `PotentialStubbingProblem` in a Mockito test | Stubbed `saveAndFlush(stock(10L, 5))`, but the service passed its own `new StockItem()`, and entities without `equals` never match | `saveAndFlush(any(StockItem.class))` |
| `import org.aspectj.weaver.loadtime.Options` in a test | VS Code auto-complete picked the wrong class while I typed `Optional` | Check the import list after accepting a suggestion |
| `Failed to configure a DataSource: 'url' attribute is not specified` | The `resources` folder was inside the Java package, so Maven never picked up `application.yml` | Move it to `src/main/resources` |
| The first charge for an order would always fail | `findByOrderId(...).orElseThrow(...)`, but a new order is supposed to have no payment yet | Keep the `Optional` and check `isPresent()` |
| A retry with the same amount would look like a mismatch | `!=` on two `BigDecimal`s compares references | `compareTo(...) != 0` |
| 404 for a wrong amount and 409 for a missing payment | The two statuses were swapped in `GlobalExceptionHandler` | Swap them back; the controller tests now check status and title |
| GET and refund returned 400 | `@RequestParam` on an id that's in the path | `@PathVariable` |
| 401 "Bearer token is malformed" | `$TOKEN` was empty; a shell variable only exists in the tab where it was set | Log in again in the same tab |
| `Child module ... order-service does not exist` when building from the root | I added it to `<modules>` before it had a `pom.xml` | Create the module's `pom.xml` first |
| A paid order looked like a failed call | `PaymentResponse` had a field of type `PaymentResponse` instead of `PaymentStatus`, so Jackson couldn't read the reply | Use the right type |
| 500s and timeouts went straight past my `catch` | I caught `RemoteServiceException`, the one I throw, instead of `RestClientException`, the one Spring throws | Catch theirs, throw yours |
| Order total of 750 instead of 350 | `total.add(price).multiply(quantity)` multiplies the whole running total | `total.add(price.multiply(quantity))`, and test totals with two items |
| Out-of-stock orders were charged and `CONFIRMED` | A `catch` block doesn't end the method, so the code carried on to the payment | `return` at the end of the `catch` |
| A timeout while reserving left stock held | Only `StockUnavailableException` was caught | Catch `RemoteServiceException` too, and release every item that was tried |
| `'dependencies.dependency.version' ... is missing` for Resilience4j | `resilience4j-bom` doesn't list the Boot 4 module, and my block was also outside `<dependencies>` | Give `resilience4j-spring-boot4` its version in the parent's `dependencyManagement` |
| `createdAt` was 5½ hours in the future | `TIMESTAMP` has no time zone, and Hibernate read it as UTC | `TIMESTAMPTZ`, in a new migration (only order-service so far) |
| Stack traces in the output of a green test run | My own log lines, from tests that make things fail on purpose | Look at the last lines: `Failures: 0, Errors: 0` and `BUILD SUCCESS` |
| All tests passed, but `settle` would have returned a 500 | `{orderId}` in the URL had no value, and no test called the new method yet | Pass the id, and write the test before trusting green |
| A test for `getPayment` that could never fail for the right reason | It was copied and still called `chargePayment` | Check that a new test fails when the code is broken |
 
---
 
## Where things stand
 
````mermaid
flowchart LR
    A["Maven skeleton"] --> B["catalog-service CRUD"]
    B --> C["Postgres + Flyway"]
    C --> D["Error handling"]
    D --> E["Unit + slice + integration tests"]
    E --> F["user-service: register + login + JWT"]
    F --> H["inventory-service: reserve + release,<br/>JWT-protected"]
    H --> I["payment-service: charge + refund"]
    I --> J["order-service: the saga"]
    J --> K["Retries, circuit breaker,<br/>settling unknown payments"]
    K --> G["Gateway,<br/>Kafka, Redis, observability,<br/>Kubernetes, CI/CD"]
    style A fill:#c8e6c9
    style B fill:#c8e6c9
    style C fill:#c8e6c9
    style D fill:#c8e6c9
    style E fill:#c8e6c9
    style F fill:#c8e6c9
    style H fill:#c8e6c9
    style I fill:#c8e6c9
    style J fill:#c8e6c9
    style K fill:#c8e6c9
    style G fill:#eeeeee
````
 
Green is done. Grey is still ahead.
 
## Quick command reference
 
````
# build everything
mvn clean install
 
# run one service
mvn spring-boot:run -pl catalog-service
mvn spring-boot:run -pl user-service
mvn spring-boot:run -pl inventory-service
mvn spring-boot:run -pl payment-service
mvn spring-boot:run -pl order-service
 
# run all five at once (containers must be up)
mvn -T 5 spring-boot:run -pl catalog-service,user-service,inventory-service,payment-service,order-service
 
# run tests for one module
mvn clean test -pl user-service
mvn clean test -pl inventory-service
mvn clean test -pl payment-service
mvn clean test -pl order-service
 
# infrastructure
cd infra && docker compose up -d
docker exec -it shopstream-postgres psql -U shopstream -d catalog_db
docker exec -it shopstream-postgres-user psql -U shopstream -d user_db
docker exec -it shopstream-postgres-inventory psql -U shopstream -d inventory_db
docker exec -it shopstream-postgres-payment psql -U shopstream -d payment_db
docker exec -it shopstream-postgres-order psql -U shopstream -d order_db
 
# health checks
curl http://localhost:8081/actuator/health
curl http://localhost:8082/actuator/health
curl http://localhost:8083/actuator/health
curl http://localhost:8084/actuator/health
curl http://localhost:8085/actuator/health
 
# register and log in
curl -i -X POST http://localhost:8082/api/auth/register -H "Content-Type: application/json" -d '{"email":"useremail@gmail.com","password":"password12"}'
curl -i -X POST http://localhost:8082/api/auth/login -H "Content-Type: application/json" -d '{"email":"useremail@gmail.com","password":"password12"}'
````
 