# Dependency audit

## HTTP transport

Modrinth metadata requests use a shared OkHttp client in `ModrinthClient.kt`. Requests retain the existing user agent, JSON accept header and 15-second connect / 30-second read timeouts. Coroutine cancellation cancels the call and responses are closed. Redirects are rejected for this fixed API endpoint.

The binary download path remains in `ParallelDownloader`. It owns range negotiation, SHA-1 verification, persisted range journals, atomic promotion, mirror fallback and the connection budget. Replacing that path requires compatibility and interruption tests before migration.

## Dependency inventory

- `com.squareup.okhttp3:okhttp:4.12.0` is the direct HTTP dependency. Its published POM lists Apache License 2.0, Okio 3.6.0 and Kotlin stdlib-jdk8 1.8.21. Gradle may select other compatible transitive versions.
- Coil Compose 2.7.0 is already used for image loading. Check the resolved Gradle dependency graph for the selected OkHttp and Okio versions and for version conflicts.
- OkHttp is used for metadata only here. Existing download files, credentials and range journals are unchanged.

Sources

- [OkHttp 4.12.0 POM](https://central.sonatype.com/artifact/com.squareup.okhttp3/okhttp/4.12.0/bundle)
- [OkHttp license](https://github.com/square/okhttp/blob/parent-4.12.0/LICENSE.txt)

## Verification

Run the Android build and dependency insight for the release runtime classpath. Exercise search, compatible-version lookup, cancellation during navigation, offline errors, non-2xx responses and required dependency installation on a device. Validate the existing download pause/resume tests separately.
