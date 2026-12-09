#!/bin/bash
# 轻舟 JVM 单测直跑器（绕开中文+空格路径破坏 Gradle test worker 的坑）
# 用法：先 ./gradlew :app:compileDebugUnitTestKotlin 编译，再跑本脚本。
# 配方来源：memory windows-gitbash-classpath-quirks（2026-11-08/11-22/11-26 实测）
#   - classpath 一律 cygpath -m 转 C:/ 正斜杠形式，分号拼接，MSYS2_ARG_CONV_EXCL 防改写
#   - 补 kotlin-stdlib 全家（缺它 NoClassDefFoundError kotlin.collections.ArrayDeque）
#   - 补 zxing core（QrCodeDecoderTest 引 BitMatrix）
#   - SuggestEngineTest 是 HistoryStoreTest.kt 里的顶层类，按文件名扫会漏，须显式列
# 基线：229 例（2026-11-26 F-50 时点）
set -e
cd "$(dirname "$0")/.."
CACHE="$HOME/.gradle/caches/modules-2/files-2.1"

CP="$(cygpath -m "$PWD/app/build/tmp/kotlin-classes/debugUnitTest")"
CP="$CP;$(cygpath -m "$PWD/app/build/tmp/kotlin-classes/debug")"
JAVAC_DIR="app/build/intermediates/javac/debug/classes"
[ -d "$JAVAC_DIR" ] && CP="$CP;$(cygpath -m "$PWD/$JAVAC_DIR")"

jar_of() { local p; p=$(find "$CACHE/$1" -name "$2" 2>/dev/null | head -1); [ -n "$p" ] && cygpath -m "$p" || true; }
CP="$CP;$(jar_of junit 'junit-4.13.2.jar')"
CP="$CP;$(jar_of org.hamcrest 'hamcrest-core-1.3.jar')"
CP="$CP;$(jar_of com.google.zxing 'core-3.5.3.jar')"
for j in $(find "$CACHE/org.jetbrains.kotlin" -name 'kotlin-stdlib*.jar' ! -name '*sources*' ! -name '*sdk*' 2>/dev/null); do
  CP="$CP;$(cygpath -m "$j")"
done

MSYS2_ARG_CONV_EXCL="*" java -cp "$CP" org.junit.runner.JUnitCore \
  com.trae.simplebrowser.WxChatTitleTest \
  com.trae.simplebrowser.core.AppUpdateTest \
  com.trae.simplebrowser.core.AsrDupIndexTest \
  com.trae.simplebrowser.core.AutoAsrRulesTest \
  com.trae.simplebrowser.core.SmartFilingTest \
  com.trae.simplebrowser.core.AsrServiceGateTest \
  com.trae.simplebrowser.core.AsrTranscriptsTest \
  com.trae.simplebrowser.core.DouyinLinkTest \
  com.trae.simplebrowser.core.DownloadFilenameTest \
  com.trae.simplebrowser.core.DownloadPayloadTest \
  com.trae.simplebrowser.core.DownloadStoreLogicTest \
  com.trae.simplebrowser.core.FolderDeepLinkTest \
  com.trae.simplebrowser.core.FolderPickerTest \
  com.trae.simplebrowser.core.HistoryStoreTest \
  com.trae.simplebrowser.core.HttpAuthEntriesTest \
  com.trae.simplebrowser.core.IconCropMathTest \
  com.trae.simplebrowser.core.KickoffHistoryTest \
  com.trae.simplebrowser.core.MediaProbeLogicTest \
  com.trae.simplebrowser.core.MultiFingerGestureTrackerTest \
  com.trae.simplebrowser.core.QrCodeDecoderTest \
  com.trae.simplebrowser.core.SearchEngineTest \
  com.trae.simplebrowser.core.SuggestEngineTest \
  com.trae.simplebrowser.core.TabManagerTest \
  com.trae.simplebrowser.core.TabMatcherTest \
  com.trae.simplebrowser.core.VideoUrlSnifferTest \
  com.trae.simplebrowser.core.YjKickoffTextTest \
  com.trae.simplebrowser.core.YuvNv21Test
