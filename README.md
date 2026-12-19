# S3 Downloader

A simple command-line downloader for Amazon S3.

Designed for users who simply want to download files from Amazon S3—nothing more, nothing less.

This document is written in English.
Japanese version: [README.ja.md](README.ja.md).

## Contents

1. [Overview](#overview)
2. [Why "Downloader"?](#why-downloader)
3. [Features](#features)
4. [Installation](#installation)
5. [Configuration](#configuration)
6. [Typical Workflow](#typical-workflow)
7. [Commands](#commands)
8. [Matching paths](#matching-paths)
9. [Tab completion](#tab-completion)
10. [Planned Features](#planned-features)
11. [Philosophy](#philosophy)
12. [Version History](#version-history)
13. [License](#license)

## Overview

S3 Downloader is a command-line utility designed to download files from Amazon S3 as simply as possible.

Unlike full-featured S3 clients, this project intentionally focuses on downloading files. Its goal is to make common download operations quick, simple, and easy to use.

## Why "Downloader"?

There are already many excellent S3 clients that support uploading, synchronization, file management, and many other advanced features.

This project does not try to replace those tools.

Instead, it focuses on a single task:

Download the requested file from Amazon S3 as quickly and simply as possible.

A typical use case is receiving a file path in an email or chat message and downloading the file immediately from the command line.

The philosophy of this project is simple:

* Keep the interface easy to learn.
* Focus on downloading.
* Leave advanced S3 management to dedicated tools.

## Features

- Interactive command-line interface
- Navigate directories (`cd`, `pwd`)
- List files and directories (`ls`, `lsr`)
- Download files from Amazon S3
- Download by file name or full path
- Command-line download mode (`-d`)
- Lightweight and easy to use

## Installation

Clone the repository.

```bash
git clone ...
```

Build with Maven.

```bash
mvn package
```

The executable JAR will be generated in the `target` directory.

Use `-h` or `--help` to display startup usage without a configuration file or an S3 connection.
The `-?` option is still supported. Pass it as `'-?'` to prevent the shell from expanding `?` as a wildcard.

## Configuration

Create a properties file such as:

```properties
accessKeyId=YOUR_ACCESS_KEY_ID
secretAccessKey=YOUR_SECRET_ACCESS_KEY
bucket=your-bucket
region=ap-northeast-1
```

The example uses the AWS Tokyo Region (`ap-northeast-1`).

| Property | Description |
| --- | --- |
| accessKeyId | AWS access key ID |
| secretAccessKey | AWS secret access key |
| bucket | Amazon S3 bucket name |
| region | AWS region |

The application validates all required properties before connecting to Amazon S3.

## Typical Workflow

Suppose your team receives the following email.

```text
The design document has been updated.

Please download the following file.

/DOCUMENTS/SPEC_SHEETS/API_USAGE.pdf
```

There are three common ways to download the file.

1. Interactive mode (change directory first)

```text
$ s3download config.properties
> cd /DOCUMENTS/SPEC_SHEETS
> dl API_USAGE.pdf
```

This is the recommended workflow when downloading multiple files from the same directory.

2. Interactive mode (download using the full path)

```text
$ s3download config.properties
> dl /DOCUMENTS/SPEC_SHEETS/API_USAGE.pdf
```

This is convenient when downloading a single file.

3. Command-line mode

```bash
$ s3download config.properties \
    -d /DOCUMENTS/SPEC_SHEETS/API_USAGE.pdf
```

This is suitable for shell scripts, batch files, or automation.

## Commands

| Command | Description |
|---------|-------------|
| `ls [-i] [target-path]` | List files and directories |
| `lsr [-i] [target-path]` | List recursively |
| cd | Change current directory |
| pwd | Show current directory |
| dl | Download a file |
| help | Show help |
| exit | Exit the application |

### Matching paths

`ls -i Documents/*.pdf` ignores case in every supplied path component. If both
`Documents/` and `documents/` exist, both are searched. Results retain their
original spelling. Put `-i` before the path. Use `ls "-i"` or `ls ./-i` to
look up a file named `-i`.

One `*` in the last path component matches zero or more characters.
`lsr -i Documents/*.pdf` traverses even directories whose names do not match
and applies the same pattern at every depth. Only matches and their ancestors
are displayed. Ignoring case and searching recursively can increase S3 requests.

### Tab completion

Press Tab at the command prompt to complete a command name. After a space
following `cd`, `dl`, `ls`, or `lsr`, Tab looks up path candidates in S3.
Paths starting with `/` are searched from the bucket root. Other paths are
searched from the current directory.

One match fills in the input without running the command. With no matches, the
input stays as it is. Multiple matches scroll into the terminal output, and the
prompt returns below the list with the input extended to the longest shared
prefix. If there is no further text in common, the input and cursor stay in place.

Tab after `ls -` or `lsr -` inserts `-i` followed by a space. With `-i`,
completion preserves typed characters and prefers lowercase at each new position
where a candidate uses it. Given `INTERNET`, `interNIC`, and `international`,
`ls -i IN` completes to `ls -i INtern`.

## Planned Features

The following features may be added in future releases.
Implementation order is not fixed.

- A function to pause scrolling to fit the screen size (similar to the ‘more’ shell command)

## Philosophy

S3 Downloader is intentionally designed to solve one problem well:

**Download the requested file from Amazon S3 quickly and simply.**

Advanced S3 operations should be handled by dedicated S3 management tools.

## Version History

### 1.5.1
- Added `-h` and `--help` to display command-line usage. Both work without quoting in zsh, where an unquoted `-?` is treated as a wildcard. The existing `'-?'` option remains available.

### 1.5.0
- Added `-i` to `ls` and `lsr` for case-insensitive path matching and tab completion.
- Fixed a bug where `lsr` did not apply wildcard matching recursively to all subdirectories.

### 1.4.0
- Added tab completion for commands and command arguments.

### 1.3.0
- Added wildcard support for `ls` and `lsr` command arguments.

### 1.2.0
- Added arguments to `ls` and `lsr`
- If the argument ends with `/`, it is treated as a directory path. Otherwise, both files and directories with an exact name match are listed.

### 1.1.0
- Added command history navigation using the Up and Down arrow keys. Invalid commands and input during file downloads are excluded from the history.
- Fixed an issue where `cd` could incorrectly accept a non-existent directory when its name was a prefix of an existing directory.

### 1.0.0
- Initial release.

## License

This project is licensed under the MIT License.

See the [LICENSE](LICENSE) file for details.
