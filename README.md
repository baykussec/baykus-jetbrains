# Baykus for JetBrains IDEs

[![JetBrains Marketplace](https://img.shields.io/jetbrains/plugin/v/38049.svg?label=JetBrains%20Marketplace)](https://plugins.jetbrains.com/plugin/38049-baykus)
[![Downloads](https://img.shields.io/jetbrains/plugin/d/38049.svg)](https://plugins.jetbrains.com/plugin/38049-baykus)

See your project's Baykus findings next to the code, in IntelliJ IDEA, GoLand, PyCharm, WebStorm and other
JetBrains IDEs (2024.2 or newer).

## What it shows
- When the project was last scanned (branch, commit, time) and its open findings by severity.
- Code, infrastructure and secret findings on their file and line.
- Vulnerable direct dependencies on their manifest line (`package.json`, `pom.xml`, `requirements.txt` and others);
  indirect ones are listed in the Baykus tool window.

The plugin scans nothing on your machine and never sends your source code. It sends the address of your git remote
(without any user name or password) to your Baykus server to find the project. Secret values are never shown.

## Get started
1. In Baykus, open **Settings**, then **General**, find **Plugin tokens** and create a token.
2. In the IDE open **Settings → Plugins → Marketplace**, search for **Baykus** and click **Install**
   ([Marketplace page](https://plugins.jetbrains.com/plugin/38049-baykus)). Or download the `.zip` from
   [releases](https://github.com/baykussec/baykus-jetbrains/releases), click the gear icon and choose
   **Install Plugin from Disk…**.
3. Open **Settings → Tools → Baykus**, enter your server address and the token, and click **Sign In**.

Open the **Baykus** tool window on the right. Use its **Refresh** button after a new scan, and **Sign Out** in the
settings to remove the token.

## How to read the results
- **Tool window:** the last scans and counts, then the findings by file. Double-click a finding to open its line,
  any other line to open it in Baykus.
- **Editor:** a finding's line is highlighted. Click the icon beside it to open the finding in Baykus.

## How to build from source
You need git and JDK 21.

```bash
git clone https://github.com/baykussec/baykus-jetbrains.git
cd baykus-jetbrains
./gradlew test buildPlugin
```

The plugin is written to `build/distributions/`.

## Troubleshooting
| Message | What to do |
| --- | --- |
| This project is not in Baykus | Add the repository in Baykus, or sign in with a token of the workspace that has it |
| Not scanned yet | Run a scan in Baykus, then refresh |
| The token is not valid any more | Create a new token and sign in again |
| Nothing is shown in an untrusted project | Trust the project, then refresh |

## Good to know
Findings belong to the last scanned commit. If a file changed since, its findings say that the line may have moved.
