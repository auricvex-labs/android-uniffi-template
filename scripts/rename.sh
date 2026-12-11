#!/usr/bin/env bash
# Rename this template to a new library name and package.
#
# Usage: scripts/rename.sh <new-kebab-name> <new-package-id>
# Example: scripts/rename.sh my-cool-lib com.example.mycoolib
#
# Replaces, everywhere in the repo (except .git/, target/ and build/):
#   android-uniffi-template -> <new-kebab-name>
#   android_uniffi_template -> <new-snake-name>
#   Android Uniffi Template -> <New Title Case Name>
#   dev.auricvex.uniffi -> <new-package-id> (also the slash form in
#   library/api/library.api and the escaped-dot form in the Dokka
#   perPackageOption regex)
# and renames:
#   rust/android-uniffi-template -> rust/<new-kebab-name>
#   <module>/src/.../dev/auricvex/uniffi -> <module>/src/.../<new package path>
#
# Run it once, before you add your own code, then run `just ci`.
set -euo pipefail

OLD_KEBAB="android-uniffi-template"
OLD_SNAKE="android_uniffi_template"
OLD_TITLE="Android Uniffi Template"
OLD_PACKAGE="dev.auricvex.uniffi"

if [ "$#" -ne 2 ] || [ -z "$1" ] || [ -z "$2" ]; then
    echo "usage: $0 <new-kebab-name> <new-package-id>" >&2
    echo "example: $0 my-cool-lib com.example.mycoolib" >&2
    exit 1
fi

NEW_KEBAB="$1"
NEW_PACKAGE="$2"
NEW_SNAKE="${NEW_KEBAB//-/_}"
OLD_PACKAGE_PATH="${OLD_PACKAGE//.//}"
NEW_PACKAGE_PATH="${NEW_PACKAGE//.//}"
# Escaped-dot form as it appears in Kotlin string literals (the Dokka
# matchingRegex in library/build.gradle.kts): dev\\.auricvex\\.uniffi
OLD_PACKAGE_ESCAPED="$(printf '%s' "$OLD_PACKAGE" | sed 's/\./\\\\\\\\./g')"
NEW_PACKAGE_ESCAPED="$(printf '%s' "$NEW_PACKAGE" | sed 's/\./\\\\\\\\./g')"

# Title Case: split on '-', capitalize each word, join with spaces.
NEW_TITLE=""
for word in ${NEW_KEBAB//-/ }; do
    first="$(printf '%s' "$word" | cut -c1 | tr '[:lower:]' '[:upper:]')"
    rest="$(printf '%s' "$word" | cut -c2-)"
    NEW_TITLE="${NEW_TITLE:+$NEW_TITLE }$first$rest"
done

if [ "$NEW_KEBAB" = "$OLD_KEBAB" ]; then
    echo "error: new name is the same as the template name" >&2
    exit 1
fi

if ! git rev-parse --show-toplevel >/dev/null 2>&1; then
    echo "error: run this script from the repository root" >&2
    exit 1
fi

echo "Renaming $OLD_KEBAB -> $NEW_KEBAB ($NEW_SNAKE, $NEW_TITLE, $NEW_PACKAGE)"

# Replace in all files except .git/, target/, build/, .gradle/ and this
# script. Plain grep (not git grep) so the rename also works on a fresh
# checkout before the first commit — same approach as
# android-jetpack-compose-template. The script itself is excluded:
# rewriting it while it runs would corrupt the running script.
# GNU sed takes bare -i; BSD sed (macOS) requires an argument.
if sed --version >/dev/null 2>&1; then SED_I=(-i); else SED_I=(-i ""); fi
grep -rl -e "$OLD_KEBAB" -e "$OLD_SNAKE" -e "$OLD_TITLE" -e "$OLD_PACKAGE" \
    -e "$OLD_PACKAGE_PATH" -e "$OLD_PACKAGE_ESCAPED" \
    --exclude-dir=.git --exclude-dir=target --exclude-dir=build \
    --exclude-dir=.gradle --exclude=rename.sh . | while IFS= read -r file; do
    sed "${SED_I[@]}" \
        -e "s/$OLD_TITLE/$NEW_TITLE/g" \
        -e "s|$OLD_PACKAGE_ESCAPED|$NEW_PACKAGE_ESCAPED|g" \
        -e "s|$OLD_PACKAGE_PATH|$NEW_PACKAGE_PATH|g" \
        -e "s/$OLD_PACKAGE/$NEW_PACKAGE/g" \
        -e "s/$OLD_KEBAB/$NEW_KEBAB/g" \
        -e "s/$OLD_SNAKE/$NEW_SNAKE/g" \
        "$file"
done

# Rename the Rust crate directory (plain mv, not git mv, so this works
# before the first commit too).
mv "rust/$OLD_KEBAB" "rust/$NEW_KEBAB"

# Move the Kotlin source trees to the new package path.
OLD_PATH="$OLD_PACKAGE_PATH"
NEW_PATH="$NEW_PACKAGE_PATH"
for src_root in library/src/main/kotlin sample/src/main/kotlin sample/src/androidTest/kotlin; do
    if [ -d "$src_root/$OLD_PATH" ]; then
        mkdir -p "$(dirname "$src_root/$NEW_PATH")"
        mv "$src_root/$OLD_PATH" "$src_root/$NEW_PATH"
    fi
done

echo "Done. Run 'just ci' to verify, then commit the rename."
