# Repository Guidelines

## Project Structure

S3 Downloader is a single-module Maven CLI for browsing Amazon S3 prefixes and downloading objects. Production code lives in `src/main/java/jp/co/comona/s3download/`. `Downloader` is the entry point and handles S3 operations and the JLine prompt. `CommandLineParser` reads startup options. `ListArgument`, `DirectoryList`, and `ListItem` handle listing criteria and display. The English and Japanese READMEs document CLI behavior. Build outputs go in `target/`.

## Build and Run

- `mvn test` runs the test suite through Maven Surefire.
- `mvn package` compiles the code, runs tests, and builds the standard and dependency-inclusive JARs.
- `java -jar "target/s3download-<version>-jar-with-dependencies.jar" -p testdata/sample.properties` starts interactive mode with a locally prepared configuration. Replace `<version>` with the project version in `pom.xml`. Add `-d "/path/to/file.pdf"` to request a single download. Use `-?` to check startup usage without connecting to S3.

## Coding Style

Match the existing Java style. Use tabs for indentation, same-line opening braces, UpperCamelCase for classes, lowerCamelCase for methods and fields, and UPPER_SNAKE_CASE for constants. Follow the Java compiler source and target settings in `pom.xml`. Maven defines no formatter or lint task.

## Testing

The POM includes JUnit Jupiter and the Vintage engine. The repository currently has no tracked test sources or configured coverage threshold. Place new tests in `src/test/java/jp/co/comona/s3download/` with names such as `CommandLineParserTest`. Keep parser and path tests independent of AWS credentials. For CLI behavior changes, record the commands and outcomes you verified.

## Commits and Pull Requests

Recent commit subjects are short and describe the change directly, for example `update print help.` Keep each commit focused. In pull requests, summarize the user-visible change, link a related issue when available, and include verification results. Update both READMEs when documented commands or options change.

## Local Configuration

A local properties file needs `accessKeyId`, `secretAccessKey`, `bucket`, and `region`. Keep credentials out of commits and sample output. Downloads go to `~/Downloads`.

## Development Workflow

- Distinguish design discussions from implementation requests.
- Do not modify files during design discussions.
- Present an implementation plan before making significant changes.
- Obtain user approval before implementing the proposed plan.
- Ask for clarification when requirements are ambiguous.
- Avoid unrelated refactoring.
- Do not commit or push changes without explicit user approval.
- Do not access live AWS resources without explicit user approval.

## Design Principles

- Prefer simple, maintainable implementations.
- Follow the DRY (Don't Repeat Yourself) principle.
- Preserve existing CLI behavior unless explicitly requested otherwise.
- Avoid unnecessary dependencies.
- Keep business logic testable independently of AWS services.
- Maintain a single source of truth. Reference existing
  configuration files instead of duplicating their contents
  in documentation.

## Communication

- Communicate with the user in Japanese.
- Explain the reasons behind important technical decisions.
- Clearly distinguish verified facts from assumptions.
- Report changes, test results, and remaining issues after implementation.
