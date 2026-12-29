#!/bin/bash
# Compila dai sorgenti ufficiali una OpenCV con i soli moduli core e imgproc e le sole funzioni
# chiamate dallo scanner. Il risultato è già nel repo: serve rifarlo solo cambiando versione o
# funzioni usate (elenco in fondo).
# Uso: utils/opencv-ridotto.sh SORGENTI CARTELLA_DI_LAVORO [abi...]
#   SORGENTI: git clone --depth 1 --branch 4.12.0 https://github.com/opencv/opencv
#   (commit 49486f61fb25722cbcf586b7f4320921d46fb38e)
set -euo pipefail
qui=$(cd "$(dirname "$0")/.." && pwd); src=$(realpath "$1"); lavoro=$(realpath -m "$2"); shift 2
sdk=${ANDROID_HOME:-$HOME/Android/Sdk}; ndk=$sdk/ndk/30.0.16248370; cmake=$sdk/cmake/3.22.1/bin
abi=("$@"); [ ${#abi[@]} -gt 0 ] || abi=(arm64-v8a armeabi-v7a x86_64)
mkdir -p "$lavoro"

core="LUT add addWeighted bitwise_1and bitwise_1or bitwise_1not compare countNonZero exp inRange log
  magnitude max mean merge min n_1minMaxLocManual multiply rotate sort split sqrt subtract sumElems"
imgproc="GaussianBlur Canny bilateralFilter blur boundingRect boxFilter calcHist
  connectedComponentsWithStats contourArea cvtColor dilate fillConvexPoly fillPoly findContours
  getPerspectiveTransform getStructuringElement morphologyEx resize threshold warpPerspective"
{
  echo "{ global: JNI_OnLoad; Java_org_opencv_core_Mat_*; Java_org_opencv_android_Utils_*;"
  for f in $core; do
    case $f in n_*) echo "Java_org_opencv_core_Core_$f;";; *) echo "Java_org_opencv_core_Core_${f}_1*;";; esac
  done
  for f in $imgproc; do echo "Java_org_opencv_imgproc_Imgproc_${f}_1*;"; done
  echo "local: *; };"
} > "$lavoro/simboli.map"

for a in "${abi[@]}"; do
  b=$lavoro/$a
  "$cmake/cmake" -S "$src" -B "$b" -G Ninja -DCMAKE_MAKE_PROGRAM="$cmake/ninja" \
    -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$a" -DANDROID_PLATFORM=24 -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_C_FLAGS="-ffunction-sections -fdata-sections -ffile-prefix-map=$src=opencv" \
    -DCMAKE_CXX_FLAGS="-ffunction-sections -fdata-sections -ffile-prefix-map=$src=opencv" \
    -DCMAKE_MODULE_LINKER_FLAGS="-Wl,--gc-sections -Wl,--version-script=$lavoro/simboli.map" \
    -DBUILD_LIST=core,imgproc,java_bindings_generator,java -DANDROID_PROJECTS_BUILD_TYPE=GRADLE -DBUILD_SHARED_LIBS=OFF -DBUILD_FAT_JAVA_LIB=OFF -DBUILD_JAVA=ON \
    -DBUILD_ANDROID_PROJECTS=OFF -DBUILD_ANDROID_EXAMPLES=OFF -DBUILD_TESTS=OFF -DBUILD_PERF_TESTS=OFF \
    -DBUILD_DOCS=OFF -DBUILD_opencv_apps=OFF -DBUILD_ZLIB=OFF -DWITH_OPENCL=OFF -DWITH_ITT=OFF -DWITH_IPP=OFF \
    -DWITH_EIGEN=OFF -DWITH_KLEIDICV=OFF -DWITH_CAROTENE=OFF -DWITH_FLATBUFFERS=OFF -DWITH_PROTOBUF=OFF -DWITH_ADE=OFF \
    -DWITH_CPUFEATURES=OFF -DCPU_DISPATCH= -DOPENCV_DISABLE_THREAD_SUPPORT=OFF \
    > "$b.configura.log" 2>&1 || { tail -30 "$b.configura.log"; exit 1; }
  # Il riepilogo di CMake finisce dentro la libreria: senza questo porterebbe con sé le cartelle di chi compila.
  sed -i -e "s|$sdk|SDK|g" -e "s|$lavoro|build|g" -e "s|$src|opencv|g" -e "s|$HOME|~|g" "$b/modules/core/version_string.inc"
  "$cmake/ninja" -C "$b" -j4 opencv_java > "$b.compila.log" 2>&1 || { tail -40 "$b.compila.log"; exit 1; }
  so=$(find "$b" -name 'libopencv_java*.so' | head -1)
  mkdir -p "$qui/app/src/main/jniLibs/$a"
  cp "$so" "$qui/app/src/main/jniLibs/$a/libopencv_java4.so"
  "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded \
    "$qui/app/src/main/jniLibs/$a/libopencv_java4.so"
  ls -l "$qui/app/src/main/jniLibs/$a/libopencv_java4.so"
done

# Le classi Java corrispondenti, generate dalla stessa compilazione.
gen=$(dirname "$(find "$lavoro/${abi[0]}" -path '*org/opencv/imgproc/Imgproc.java' | head -1)")/..
j=$qui/app/src/main/java/org/opencv; mkdir -p "$j/core" "$j/imgproc" "$j/android"
cp "$gen"/core/*.java "$j/core/"; cp "$gen"/imgproc/*.java "$j/imgproc/"
mkdir -p "$j/utils"; cp "$gen"/utils/*.java "$j/utils/"
cp "$src/modules/java/generator/android/java/org/opencv/android/Utils.java" "$j/android/"
cp "$src/LICENSE" "$j/LICENSE"
# Senza il modulo imgcodecs non esiste la lettura di immagini dalle risorse, che qui non serve.
sed -i -e '/^import org.opencv.imgcodecs.Imgcodecs;/d' -e '/^import java.io.ByteArrayOutputStream;/d' \
  -e '/public static Mat loadResource(Context context, int resourceId) throws/,/^    \/\*\*$/{/^    \/\*\*$/!d}' \
  -e '1i // Modificato per Ortix File, dicembre 2026: tolto loadResource, che richiede imgcodecs.' "$j/android/Utils.java"
