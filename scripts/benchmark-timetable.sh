#!/usr/bin/env bash
set -euo pipefail

# Set JAVA_HOME and point KOTLIN_LIB at the lib directory of a Gradle 8.11.1 distribution.
: "${JAVA_HOME:?Set JAVA_HOME to a JDK 17 installation}"
: "${KOTLIN_LIB:?Set KOTLIN_LIB to a directory containing Kotlin compiler and stdlib jars}"
project="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
build="$(mktemp -d "${TMPDIR:-/tmp}/lesson-timetable.XXXXXXXX")"
trap 'rm -rf -- "$build"' EXIT
stdlib=("$KOTLIN_LIB"/kotlin-stdlib-*.jar)
annotations=("$KOTLIN_LIB"/annotations-*.jar)
export CARGO_TARGET_DIR="$build/rust"
cargo build --manifest-path "$project/native/lesson-ocr/Cargo.toml" --locked --offline --release

case "$(uname -s)" in
    Linux) platform=linux ;;
    Darwin) platform=darwin ;;
    *) printf 'The host benchmark requires Linux or macOS.\n' >&2; exit 1 ;;
esac
if [[ $platform == darwin ]]; then
    library="$build/liblesson_ocr.dylib"
else
    library="$build/liblesson_ocr.so"
fi

cc -O2 -shared -fPIC -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/$platform" \
    "$project/native/lesson-ocr/jni.c" "$CARGO_TARGET_DIR/release/liblesson_ocr.a" \
    -o "$library"

# The benchmark compiles the unchanged Room entities with annotation-only stand-ins.
# It deliberately does not measure Room or Android rendering.
cat >"$build/RoomAnnotations.kt" <<'EOF'
package androidx.room
import kotlin.reflect.KClass
annotation class ColumnInfo(val defaultValue: String = "")
annotation class Entity(val tableName: String = "", val foreignKeys: Array<ForeignKey> = [],
    val indices: Array<Index> = [], val primaryKeys: Array<String> = [])
annotation class ForeignKey(val entity: KClass<*>, val parentColumns: Array<String>,
    val childColumns: Array<String>, val onDelete: Int = 0) {
    companion object { const val CASCADE = 5; const val SET_NULL = 2 }
}
annotation class Index(vararg val value: String, val unique: Boolean = false)
annotation class PrimaryKey(val autoGenerate: Boolean = false)
EOF

src="$project/app/src/main/java/app/lesson"
"$JAVA_HOME/bin/java" -cp "$KOTLIN_LIB/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -no-stdlib -no-reflect -classpath "${stdlib[0]}:${annotations[0]}" -jvm-target 17 -d "$build/benchmark.jar" \
    "$build/RoomAnnotations.kt" "$src/data/Entities.kt" "$src/data/LessonTimetable.kt" \
    "$src/data/NativeTimetable.kt" "$src/nativecore/LessonNativeLibrary.kt" "$src/diary/NativeDiaryPixels.kt" \
    "$project/scripts/benchmark/Timetable.kt"
"$JAVA_HOME/bin/java" -Xms128m -Xmx512m -Djava.library.path="$build" \
    -cp "$build/benchmark.jar:${stdlib[0]}" app.lesson.data.TimetableKt
