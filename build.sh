#!/bin/bash
# 呆萌定制安装器本地构建脚本
# 不用 Gradle、不推 workflow 文件，直接用 JDK + Android SDK 命令行工具编译。
# 首次运行会自动下载 JDK 17 和 Android SDK 到 ~/workspace/tools/（约 500MB）。
# 签名用项目正式 keystore：~/workspace/wcx-dist/keys/daimeng-release.jks，
# 口令从同目录的 daimeng-release-password.txt 首行读取（该文件不进仓库）。
# 用法：./build.sh            # 编译 + 签名，产物 build/daimeng-installer.apk
#       ./build.sh --deploy   # 另把产物拷到网站下载目录 web/dl/daimeng-installer.apk
set -e
ROOT="$(cd "$(dirname "$0")" && pwd)"
TOOLS="$HOME/workspace/tools"
SDK="$TOOLS/android-sdk"
JDK_DIR="$TOOLS/jdk-17"
KEYSTORE="$HOME/workspace/wcx-dist/keys/daimeng-release.jks"
KSPASS_FILE="$HOME/workspace/wcx-dist/keys/daimeng-release-password.txt"
BUILD="$ROOT/build"

# ---- 1. JDK 17 ----
if [ ! -x "$JDK_DIR/bin/javac" ]; then
  echo "下载 Temurin JDK 17 ..."
  mkdir -p "$TOOLS"
  curl -sL -o "$TOOLS/jdk17.tar.gz" \
    "https://api.adoptium.net/v3/binary/latest/17/ga/linux/x64/jdk/hotspot/normal/eclipse"
  mkdir -p "$JDK_DIR"
  tar -xzf "$TOOLS/jdk17.tar.gz" -C "$JDK_DIR" --strip-components=1
fi
export JAVA_HOME="$JDK_DIR"
export PATH="$JDK_DIR/bin:$PATH"

# ---- 2. Android SDK 命令行工具 ----
if [ ! -x "$SDK/cmdline-tools/latest/bin/sdkmanager" ]; then
  echo "下载 Android SDK cmdline-tools ..."
  mkdir -p "$TOOLS"
  curl -sL -o "$TOOLS/cmdtools.zip" \
    "https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip"
  mkdir -p "$SDK/cmdline-tools"
  rm -rf "$SDK/cmdline-tools/latest"
  unzip -q "$TOOLS/cmdtools.zip" -d "$SDK/cmdline-tools/tmp"
  mv "$SDK/cmdline-tools/tmp/cmdline-tools" "$SDK/cmdline-tools/latest"
  rm -rf "$SDK/cmdline-tools/tmp"
fi
export ANDROID_HOME="$SDK"
export ANDROID_SDK_ROOT="$SDK"

# ---- 3. 平台与构建工具 ----
# 注意：本机出口走代理，Java 的 HttpURLConnection 过该代理会直接失败
# （doTunneling NoSuchElementException），sdkmanager 无法联网。
# 改用 curl（走环境代理变量，能通）直接下载官方 zip 包解压安装。
if [ ! -f "$SDK/platforms/android-34/android.jar" ]; then
  echo "下载 Android 34 平台 ..."
  mkdir -p "$TOOLS"
  curl -sL -o "$TOOLS/platform-34.zip" \
    "https://dl.google.com/android/repository/platform-34-ext12_r01.zip"
  mkdir -p "$SDK/platforms"
  rm -rf /tmp/plat34 "$SDK/platforms/android-34"
  unzip -q -o "$TOOLS/platform-34.zip" -d /tmp/plat34
  mv /tmp/plat34/android-34-ext12 "$SDK/platforms/android-34"
  rm -rf /tmp/plat34
fi
if [ ! -x "$SDK/build-tools/34.0.0/aapt2" ]; then
  echo "下载 Android 构建工具 34.0.0 ..."
  mkdir -p "$TOOLS"
  curl -sL -o "$TOOLS/build-tools-34.zip" \
    "https://dl.google.com/android/repository/build-tools_r34-linux.zip"
  mkdir -p "$SDK/build-tools"
  rm -rf /tmp/bt34 "$SDK/build-tools/34.0.0"
  unzip -q -o "$TOOLS/build-tools-34.zip" -d /tmp/bt34
  mv /tmp/bt34/android-14 "$SDK/build-tools/34.0.0"
  rm -rf /tmp/bt34
  chmod +x "$SDK/build-tools/34.0.0/aapt2" "$SDK/build-tools/34.0.0/d8" \
    "$SDK/build-tools/34.0.0/zipalign" "$SDK/build-tools/34.0.0/apksigner"
fi
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
AAPT2="$SDK/build-tools/34.0.0/aapt2"
D8="$SDK/build-tools/34.0.0/d8"
ZIPALIGN="$SDK/build-tools/34.0.0/zipalign"
APKSIGNER="$SDK/build-tools/34.0.0/apksigner"

# ---- 4. 编译资源并链接（先出 R.java，代码里引用了 R.drawable.avatar） ----
rm -rf "$BUILD"
mkdir -p "$BUILD/classes" "$BUILD/dex" "$BUILD/generated"
echo "aapt2 ..."
"$AAPT2" compile --dir "$ROOT/app/src/main/res" -o "$BUILD/res.zip"
"$AAPT2" link -I "$ANDROID_JAR" --manifest "$ROOT/app/src/main/AndroidManifest.xml" \
  --target-sdk-version 34 --min-sdk-version 28 --java "$BUILD/generated" \
  -R "$BUILD/res.zip" -o "$BUILD/app-unsigned.apk" --auto-add-overlay

# ---- 5. 编译 Java（含生成的 R.java）----
echo "javac ..."
find "$ROOT/app/src/main/java" -name "*.java" > "$BUILD/sources.txt"
find "$BUILD/generated" -name "*.java" >> "$BUILD/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$ANDROID_JAR" \
  -d "$BUILD/classes" @"$BUILD/sources.txt"

echo "d8 ..."
(cd "$BUILD/classes" && jar cf "$BUILD/app-classes.jar" .)
"$D8" --min-api 28 --output "$BUILD/dex" "$BUILD/app-classes.jar"

# ---- 6. 加入 dex、对齐、签名 ----
python3 - "$BUILD/app-unsigned.apk" "$BUILD/dex/classes.dex" <<'EOF'
import sys, zipfile
apk, dex = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(apk, "a", zipfile.ZIP_DEFLATED) as z:
    z.write(dex, "classes.dex")
EOF
"$ZIPALIGN" -f 4 "$BUILD/app-unsigned.apk" "$BUILD/app-aligned.apk"
if [ ! -f "$KEYSTORE" ] || [ ! -f "$KSPASS_FILE" ]; then
  echo "找不到 keystore 或口令文件：$KEYSTORE"
  echo "已产出未签名包：$BUILD/app-aligned.apk"
  exit 1
fi
# apksigner 的 file: 口令要求行尾有换行；原始备份文件没有换行，复制两份补换行使用
#（keystore 口令与 key 口令各用一个文件，复用同一文件第二次读会到 EOF）。
KSPASS_TMP="$(mktemp)"; KEYPASS_TMP="$(mktemp)"
{ cat "$KSPASS_FILE"; echo; } > "$KSPASS_TMP"
{ cat "$KSPASS_FILE"; echo; } > "$KEYPASS_TMP"
chmod 600 "$KSPASS_TMP" "$KEYPASS_TMP"
trap 'rm -f "$KSPASS_TMP" "$KEYPASS_TMP"' EXIT
"$APKSIGNER" sign --ks "$KEYSTORE" --ks-key-alias daimeng \
  --ks-pass "file:$KSPASS_TMP" --key-pass "file:$KEYPASS_TMP" \
  --out "$BUILD/daimeng-installer.apk" "$BUILD/app-aligned.apk"
"$APKSIGNER" verify --verbose "$BUILD/daimeng-installer.apk" | tail -3
ls -la "$BUILD/daimeng-installer.apk"

if [ "$1" = "--deploy" ]; then
  DL_DIR="$HOME/workspace/downloads/netease/web/dl"
  mkdir -p "$DL_DIR"
  cp "$BUILD/daimeng-installer.apk" "$DL_DIR/daimeng-installer.apk"
  echo "已部署到 $DL_DIR/daimeng-installer.apk"
  echo "下载地址：https://www.yixiaodian.top/dl/daimeng-installer.apk"
fi
