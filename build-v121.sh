#!/bin/bash
exec >> /home/hatch/workspace/audio-workbench/build-v121.log 2>&1
echo "=== v1.2.1 build start $(date -Is) ==="
export JAVA_HOME=/home/hatch/workspace/toolchain/jdk
export ANDROID_HOME=/home/hatch/workspace/toolchain/android-sdk
export ANDROID_SDK_ROOT=$ANDROID_HOME
export GRADLE_OPTS="-Djava.net.preferIPv4Stack=true"
export GRADLE_USER_HOME=/home/hatch/workspace/toolchain/gradle-home-audioworkbench
cd /home/hatch/workspace/audio-workbench
G=/home/hatch/workspace/toolchain/gradle-8.7/bin/gradle
JV="-Xmx2048m -Dfile.encoding=UTF-8 -Djava.net.preferIPv4Stack=true"
$G assembleDebug --offline -Pkotlin.compiler.execution.strategy=in-process --console=plain -I /home/hatch/workspace/toolchain/local-repo-init.gradle -Dorg.gradle.jvmargs="$JV" -Dorg.gradle.daemon.idletimeout=14400000
echo "ASSEMBLE_EXIT=$?"
ls -la app/build/outputs/apk/debug/ 2>/dev/null
echo "=== v1.2.1 build end $(date -Is) ==="
