#!/bin/bash
# Flint's arm64 build of LWJGL 2's macOS native (liblwjgl.dylib), so Minecraft 1.8.9 runs natively on Apple silicon
# instead of under Rosetta 2.
#
# Mojang's 1.8.9 uses LWJGL 2.9.2-nightly-20140822 on macOS, whose native is x86_64/i386 only. This builds the same
# native code from LWJGL's own BSD-3 source (github.com/LWJGL/lwjgl; its license is kept in LICENSE-LWJGL beside this
# script) for arm64, plus Flint's fixes in flint-lwjgl2.patch:
#   - display modes: no crash when CoreGraphics returns no mode or no pixel encoding (CGDisplayModeCopyPixelEncoding is
#     deprecated and looked up at run time); a clear LWJGLException instead when no display is visible at all;
#   - OpenAL/OpenCL loading through dlopen/dlsym instead of NSAddImage/NSLookupSymbolInImage (deprecated since 10.5);
#   - AppKit on the main thread: an arm64 process on current macOS ends at "-[NSOpenGLContext setView:] must be called from
#     the main thread", which LWJGL 2 called from the game's thread. setView/clearDrawable/update of the OpenGL context and
#     the window/mouse settings it changed from there now run on the main thread (update only when the view's size or
#     scale changed, instead of every frame).
#
# Source pins:
#   NATIVE_COMMIT  the last LWJGL commit before the 2014-08-22 nightly: the native C/Objective-C code Mojang's jar expects.
#   GEN_COMMIT     the first commit whose code generator runs on javac (2014-09-15). Its templates differ from
#                  NATIVE_COMMIT's only in imports (com.sun.mirror -> javax.lang.model), so the generated natives are the
#                  ones the nightly had; its hand-written natives equal NATIVE_COMMIT's except one AWT mouse file, which
#                  is taken from NATIVE_COMMIT.
#
# Needs a Mac with Xcode's command line tools (clang) and a JDK 21 (only for the code generator and JNI headers).
#   usage: bash build.sh [work dir]   (default: ~/flint-lwjgl2-build)
# Output: liblwjgl-arm64.dylib beside this script, and its sha256 (pinned in app/src-tauri/src/lwjgl2_mac.rs).
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
WORK="${1:-$HOME/flint-lwjgl2-build}"
REPO=https://github.com/LWJGL/lwjgl.git
NATIVE_COMMIT=30412de2295aa70658524d397aad557cdca63d64
GEN_COMMIT=e08c0fbf5693f3247a0657f75bca6373e71bc0a2
JDK="${JAVA_HOME:-$(/usr/libexec/java_home -v 21)}"
JAVAC="$JDK/bin/javac"
CC=clang
ARCH=arm64
MIN_MACOS=11.0

echo "JDK: $JDK"
"$JAVAC" -version
$CC --version | head -1
xcrun --show-sdk-version

mkdir -p "$WORK"
SRC="$WORK/lwjgl"
if [ ! -d "$SRC/.git" ]; then
	git clone --quiet "$REPO" "$SRC"
fi
git -C "$SRC" fetch --quiet origin 2>/dev/null || true
git -C "$SRC" checkout --quiet --force "$GEN_COMMIT"
git -C "$SRC" clean --quiet -fdx
git -C "$SRC" checkout --quiet "$NATIVE_COMMIT" -- src/native/macosx/org_lwjgl_opengl_MacOSXAWTMouse.m
# The hand-written macOS natives must now be exactly NATIVE_COMMIT's.
git -C "$SRC" diff --quiet "$NATIVE_COMMIT" -- src/native/macosx src/native/common ":!src/native/common/opengles"
git -C "$SRC" apply "$HERE/flint-lwjgl2.patch"

cd "$SRC"
# Build tool only (changes no generated output): javac 9+ refuses Filer.createSourceFile for a type that is also one of
# its inputs, and every template shares its name with the class generated from it (javac 6-8 allowed that). The same
# file is written as a SOURCE_OUTPUT resource instead.
sed -i '' 's|env.getFiler().createSourceFile(Utils.getQualifiedClassName(e), env.getElementUtils().getPackageOf(e))|env.getFiler().createResource(javax.tools.StandardLocation.SOURCE_OUTPUT, env.getElementUtils().getPackageOf(e).getQualifiedName().toString(), Utils.getSimpleClassName(e) + ".java")|' \
	src/java/org/lwjgl/util/generator/GeneratorVisitor.java
grep -q 'javax.tools.StandardLocation.SOURCE_OUTPUT' src/java/org/lwjgl/util/generator/GeneratorVisitor.java
# LWJGL's own later fix (a570c1c0): this template's file name didn't match its interface's.
mv src/templates/org/lwjgl/opengl/EXT_cg_shader.java src/templates/org/lwjgl/opengl/EXT_Cg_shader.java.tmp
mv src/templates/org/lwjgl/opengl/EXT_Cg_shader.java.tmp src/templates/org/lwjgl/opengl/EXT_Cg_shader.java
BIN="$WORK/bin"
GEN_NATIVE="src/native/generated"
HEADERS="$WORK/headers"
OBJ="$WORK/obj-$ARCH"
rm -rf "$BIN" "$HEADERS" "$OBJ" "$WORK/classes"
mkdir -p "$BIN" "$HEADERS" "$OBJ" "$WORK/classes" src/generated "$GEN_NATIVE/openal" "$GEN_NATIVE/opengl" "$GEN_NATIVE/opencl"
JFLAGS=(-nowarn -Xlint:none -source 8 -target 8 -encoding UTF-8)

echo "== code generator"
"$JAVAC" "${JFLAGS[@]}" -d "$BIN" -sourcepath src/java $(find src/java/org/lwjgl/util/generator -name '*.java')
"$JAVAC" "${JFLAGS[@]}" -d "$BIN" -sourcepath src/java \
	src/java/org/lwjgl/PointerWrapper.java src/java/org/lwjgl/PointerBuffer.java \
	src/java/org/lwjgl/opengl/GLSync.java src/java/org/lwjgl/opengl/AMDDebugOutputCallback.java \
	src/java/org/lwjgl/opengl/ARBDebugOutputCallback.java src/java/org/lwjgl/opengl/KHRDebugCallback.java \
	src/java/org/lwjgl/opencl/CLPlatform.java src/java/org/lwjgl/opencl/CLDevice.java src/java/org/lwjgl/opencl/CLContext.java \
	src/java/org/lwjgl/opencl/CLCommandQueue.java src/java/org/lwjgl/opencl/CLMem.java src/java/org/lwjgl/opencl/CL*Callback.java \
	src/java/org/lwjgl/opencl/CLNativeKernel.java src/java/org/lwjgl/opencl/CLFunctionAddress.java

templates() { # dir, name patterns...
	local dir="$1"; shift
	for p in "$@"; do ls "$dir"/$p 2>/dev/null || true; done | sort -u
}
AL_T=$(templates src/templates/org/lwjgl/openal 'AL*.java' 'EFX*.java')
GL_T=$(templates src/templates/org/lwjgl/opengl 'GL*.java' 'ARB*.java' 'EXT*.java' 'KHR*.java' 'AMD*.java' 'APPLE*.java' 'ATI*.java' 'NV*.java' 'NVX*.java' 'HP*.java' 'IBM*.java' 'SUN*.java' 'SGIS*.java' 'GREMEDY*.java' 'INTEL*.java')
CL_T=$(templates src/templates/org/lwjgl/opencl 'CL*.java' 'KHR*.java' 'EXT*.java' 'APPLE*.java' 'AMD*.java' 'INTEL*.java' 'NV*.java')
CP="src/java:src/templates:$BIN"
process() { # processor, native out dir or "", extra args..., -- templates
	local processor="$1" out="$2"; shift 2
	local extra=()
	while [ "$1" != "--" ]; do extra+=("$1"); shift; done
	shift
	local dest=()
	[ -n "$out" ] && dest=(-d "$out")
	"$JAVAC" "${JFLAGS[@]}" -proc:only -processor "$processor" -cp "$CP" -s src/generated ${dest[@]+"${dest[@]}"} ${extra[@]+"${extra[@]}"} "$@"
}
echo "== generate OpenAL, OpenGL, OpenCL"
process org.lwjgl.util.generator.GeneratorProcessor "$GEN_NATIVE/openal" -Abinpath="$BIN" -Atypemap=org.lwjgl.util.generator.openal.ALTypeMap -- $AL_T
process org.lwjgl.util.generator.GeneratorProcessor "$GEN_NATIVE/opengl" -Abinpath="$BIN" -Atypemap=org.lwjgl.util.generator.opengl.GLTypeMap -Acontextspecific -- $GL_T
process org.lwjgl.util.generator.opengl.GLGeneratorProcessor "" -Acontextspecific -- $GL_T
process org.lwjgl.util.generator.opengl.GLReferencesGeneratorProcessor "" -- $GL_T
process org.lwjgl.util.generator.GeneratorProcessor "$GEN_NATIVE/opencl" -Abinpath="$BIN" -Acontextspecific -Atypemap=org.lwjgl.util.generator.opencl.CLTypeMap -- $CL_T
process org.lwjgl.util.generator.opencl.CLGeneratorProcessor "" -Acontextspecific -- $CL_T

echo "== JNI headers"
# The classes whose headers the macOS and common natives include (javac -h writes them, constants included).
NEEDED=$(cat src/native/macosx/*.m src/native/macosx/*.c src/native/macosx/*.h src/native/common/*.c src/native/common/*.h src/native/common/opengl/*.c src/native/common/opengl/*.h \
	| grep -o '"org_lwjgl_[A-Za-z0-9_]*\.h"' | tr -d '"' | sed 's/\.h$//' | sort -u)
CLASSES=()
for h in $NEEDED; do
	f="src/java/$(echo "$h" | tr _ /).java"
	[ -f "$f" ] || f="src/generated/$(echo "$h" | tr _ /).java"
	[ -f "$f" ] || { echo "no source for $h"; exit 1; }
	grep -q ' native ' "$f" && CLASSES+=("$f")
done
"$JAVAC" "${JFLAGS[@]}" -d "$WORK/classes" -h "$HEADERS" -cp libs/jinput.jar:libs/AppleJavaExtensions.jar:libs/lzma.jar -sourcepath src/java:src/generated -implicit:none "${CLASSES[@]}"
# MacOSXSysImplementation has no native methods (javac -h skips it) but the natives read its JNI_VERSION.
JNI_VERSION=$(sed -n 's/.*private static final int JNI_VERSION = \([0-9]*\);.*/\1/p' src/java/org/lwjgl/MacOSXSysImplementation.java)
[ -n "$JNI_VERSION" ]
printf '#ifndef _Included_org_lwjgl_MacOSXSysImplementation\n#define _Included_org_lwjgl_MacOSXSysImplementation\n#define org_lwjgl_MacOSXSysImplementation_JNI_VERSION %sL\n#endif\n' "$JNI_VERSION" > "$HEADERS/org_lwjgl_MacOSXSysImplementation.h"
for h in $NEEDED; do
	case "$h" in org_lwjgl_opengles_*) continue ;; esac
	[ -f "$HEADERS/$h.h" ] || { echo "missing header $h.h"; exit 1; }
done

echo "== compile ($ARCH, macOS $MIN_MACOS)"
# <JavaVM/jawt_md.h> was Apple's Java 6 header (JavaVM.framework, gone from current SDKs): point it at the JDK's.
mkdir -p "$WORK/compat/JavaVM"
echo '#include <jawt_md.h>' > "$WORK/compat/JavaVM/jawt_md.h"
CFLAGS=(-arch "$ARCH" -mmacosx-version-min="$MIN_MACOS" -ObjC -O2 -fPIC -fcommon -Wall -Wno-deprecated-declarations -Wno-unused-variable -Wno-unused-function
	-I"$JDK/include" -I"$JDK/include/darwin" -I"$WORK/compat" -I"$HEADERS" -Isrc/native/common -Isrc/native/common/opengl -Isrc/native/macosx)
for f in src/native/macosx/*.m src/native/macosx/*.c src/native/common/*.c src/native/common/opengl/*.c \
	"$GEN_NATIVE"/openal/*.c "$GEN_NATIVE"/opencl/*.c "$GEN_NATIVE"/opengl/*.c; do
	o="$OBJ/$(basename "${f%.*}").o"
	$CC "${CFLAGS[@]}" -c "$f" -o "$o" 2> "$o.log" || { cat "$o.log"; exit 1; }
	grep -i "error\|warning" "$o.log" | head -3 || true
done

echo "== link"
SYMBOLS="$WORK/lwjgl.symbols"
nm -g "$OBJ"/*.o | awk '$2 == "T" && ($3 ~ /^_Java_/ || $3 ~ /^_JNI_/) { print $3 }' | sort -u > "$SYMBOLS"
OUT="$WORK/liblwjgl-$ARCH.dylib"
$CC -arch "$ARCH" -mmacosx-version-min="$MIN_MACOS" -dynamiclib -o "$OUT" -install_name liblwjgl.dylib \
	-exported_symbols_list "$SYMBOLS" "$OBJ"/*.o \
	-framework Foundation -weak_framework AppKit -framework Carbon -framework OpenGL -framework QuartzCore \
	-L"$JDK/lib" -ljawt
strip -S -x "$OUT"
codesign --force --sign - "$OUT"

echo "== check exports against Mojang's 2.9.2-nightly-20140822 macOS native"
nm -gU "$OUT" | awk '{ print $3 }' | sort -u > "$WORK/exports-built.txt"
missing=$(comm -23 <(tr -d '\r' < "$HERE/exports-2.9.2-nightly-20140822.txt") "$WORK/exports-built.txt")
if [ -n "$missing" ]; then
	echo "missing exports:"; echo "$missing"; exit 1
fi
echo "all $(wc -l < "$HERE/exports-2.9.2-nightly-20140822.txt" | tr -d ' ') exports present ($(wc -l < "$WORK/exports-built.txt" | tr -d ' ') built)"

cp "$OUT" "$HERE/liblwjgl-arm64.dylib"
file "$HERE/liblwjgl-arm64.dylib"
otool -L "$HERE/liblwjgl-arm64.dylib"
shasum -a 256 "$HERE/liblwjgl-arm64.dylib"
