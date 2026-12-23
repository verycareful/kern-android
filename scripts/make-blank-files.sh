#!/usr/bin/env bash
# SPDX-License-Identifier: AGPL-3.0-or-later
# Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)
#
# Writes assets/blank/blank.docx and blank.xlsx, the files Create copies for a new Word or Excel
# file. Run it when scripts/BlankFiles.java or the Apache POI version changes.
#
# usage: scripts/make-blank-files.sh
# GRADLE names the Gradle to use; the default is `gradle` on the path.
set -euo pipefail

cd "$(git -C "$(dirname "${BASH_SOURCE[0]}")" rev-parse --show-toplevel)"
read -ra gradle <<< "${GRADLE:-gradle}"
classpath="$("${gradle[@]}" -q -I scripts/blank-files-classpath.gradle printPoiClasspath | tail -n 1)"
mkdir -p assets/blank
java -cp "$classpath" scripts/BlankFiles.java assets/blank
ls -l assets/blank
