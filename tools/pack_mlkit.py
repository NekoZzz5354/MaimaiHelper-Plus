"""Build libs/mlkit-all.jar for the offline ML Kit Chinese OCR fallback.

ML Kit's bundled text recognizer normally ships as an Android library + AAR
manifests. This project builds APKs with raw aapt2/javac/R8, so we bundle the
needed classes into a single jar, copy the OCR model assets and the native
`.so` files. The closure is conservative: every class reachable from the
public API seeds plus the Chinese recognizer and bundled-common artifacts.

Usage:
    python tools/pack_mlkit.py [path-to-aar-cache-dir] [project-root]
"""
import io
import os
import re
import sys
import zipfile
from collections import deque

WORKSPACE = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
AAR_DIR = sys.argv[1] if len(sys.argv) > 1 else os.path.join(WORKSPACE, ".tmp-mlkit")
PROJECT = sys.argv[2] if len(sys.argv) > 2 else os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

# First hit wins for duplicate classes. Order follows the resolved POM graph.
PREFERRED = [
    "play-services-mlkit-text-recognition-chinese-16.0.2.aar",
    "text-recognition-chinese-16.0.1.aar",
    "play-services-mlkit-text-recognition-common-19.1.1.aar",
    "text-recognition-bundled-common-17.0.0.aar",
    "common-18.11.0.aar",
    "vision-common-17.3.0.aar",
    "vision-interfaces-16.3.0.aar",
    "image-1.0.0-beta1.aar",
    "play-services-base-18.5.0.aar",
    "play-services-basement-18.9.0.aar",
    "play-services-tasks-18.2.0.aar",
    "firebase-components-16.1.0.aar",
    "firebase-encoders-json-17.1.0.aar",
    "firebase-encoders-16.1.0.jar",
    "firebase-annotations-16.0.0.jar",
    "transport-runtime-2.2.6.aar",
    "transport-backend-cct-2.3.3.aar",
    "transport-api-2.2.1.aar",
    "core-1.9.0.aar",
    "activity-1.6.0.aar",
    "fragment-1.3.6.aar",
    "collection-1.1.0.jar",
    "annotation-1.3.0.jar",
    "annotation-experimental-1.3.0.aar",
    "lifecycle-common-2.4.0.jar",
    "lifecycle-runtime-2.5.1.aar",
    "lifecycle-viewmodel-2.5.1.aar",
    "lifecycle-process-2.4.1.aar",
    "lifecycle-livedata-core-2.3.1.aar",
    "savedstate-1.2.0.aar",
    "appcompat-1.6.1.aar",
    "core-ktx-1.8.0.aar",
    "kotlin-stdlib-1.7.10.jar",
    "kotlin-stdlib-common-1.7.10.jar",
    "kotlinx-coroutines-android-1.6.1.jar",
    "concurrent-futures-1.0.0.jar",
    "listenablefuture-1.0.jar",
    "javax.inject-1.jar",
    "startup-runtime-1.1.1.aar",
    "tracing-1.0.0.aar",
    "core-runtime-2.1.0.aar",
    "core-common-2.1.0.jar",
]

FORCED_ARTIFACTS = {
    "text-recognition-chinese-16.0.1.aar",
    "text-recognition-bundled-common-17.0.0.aar",
    "play-services-mlkit-text-recognition-chinese-16.0.2.aar",
}

SEEDS = [
    "com/google/mlkit/vision/text/TextRecognition",
    "com/google/mlkit/vision/text/TextRecognizer",
    "com/google/mlkit/vision/text/Text",
    "com/google/mlkit/vision/text/chinese/ChineseTextRecognizerOptions",
    "com/google/mlkit/vision/text/chinese/ChineseTextRecognizerOptions$Builder",
    "com/google/mlkit/vision/common/InputImage",
    "com/google/mlkit/vision/common/InputImage$Builder",
    "com/google/android/gms/tasks/Task",
    "com/google/android/gms/tasks/OnSuccessListener",
    "com/google/android/gms/tasks/OnFailureListener",
    "com/google/mlkit/common/sdkinternal/MlKitContext",
    "com/google/mlkit/common/internal/CommonComponentRegistrar",
    "com/google/mlkit/vision/common/internal/VisionCommonRegistrar",
    "com/google/mlkit/vision/text/internal/TextRegistrar",
    "com/google/android/gms/dynamite/DynamiteModule",
    "com/google/android/gms/dynamite/DynamiteModule$LoadingException",
    "com/google/android/gms/dynamite/DynamiteModule$DynamiteLoaderClassLoader",
    "com/google/android/gms/dynamite/DynamiteModule$Version",
    "com/google/mlkit/vision/text/bundled/common/BundledTextRecognizerCreator",
    "com/google/android/gms/dynamite/descriptors/com/google/mlkit/dynamite/text/chinese/ModuleDescriptor",
    "com/google/android/gms/dynamite/descriptors/com/google/mlkit/dynamite/text/common/ModuleDescriptor",
]

class_pool = {}
class_owner = {}
for artifact in PREFERRED:
    path = os.path.join(AAR_DIR, artifact)
    if not os.path.exists(path):
        print("MISSING ARTIFACT", artifact)
        continue
    zf = zipfile.ZipFile(path)
    if "classes.jar" in zf.namelist():
        inner = zipfile.ZipFile(io.BytesIO(zf.read("classes.jar")))
    else:
        inner = zf
    for name in inner.namelist():
        if not name.endswith(".class") or name.startswith("META-INF/"):
            continue
        cn = name[:-6]
        if cn in class_owner:
            continue
        class_owner[cn] = artifact
        class_pool[cn] = inner.read(name)

known = set(class_pool)
token = re.compile(rb"[A-Za-z_][A-Za-z0-9_$]*(?:/[A-Za-z0-9_$]+)+")


def refs(data):
    out = set()
    for match in token.finditer(data):
        name = match.group(0).decode("ascii", "ignore")
        if name.startswith("L") and name[1:] in known:
            out.add(name[1:])
        elif name in known:
            out.add(name)
    return out


seeds = set()
for seed in SEEDS:
    if seed in known:
        seeds.add(seed)
    else:
        print("seed not in pool:", seed)
for cn, artifact in class_owner.items():
    if artifact in FORCED_ARTIFACTS:
        seeds.add(cn)

reachable = set()
queue = deque(sorted(seeds))
while queue:
    cn = queue.popleft()
    if cn in reachable:
        continue
    reachable.add(cn)
    data = class_pool.get(cn)
    if data is None:
        continue
    for ref in refs(data):
        if ref not in reachable:
            queue.append(ref)

jar_path = os.path.join(PROJECT, "libs", "mlkit-all.jar")
os.makedirs(os.path.dirname(jar_path), exist_ok=True)
with zipfile.ZipFile(jar_path, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as jar:
    # Raw-byte reference scanning can merge a class name with a preceding
    # constant-pool length byte (e.g. 0x48 = 'H'), so the closure is best-effort.
    # Ship every class from the resolved artifact set to keep reflection and
    # verifier-time references resolvable; R8 still strips what is unreachable
    # outside the kept com.google.* packages.
    for cn in sorted(class_pool):
        jar.writestr(cn + ".class", class_pool[cn])
print("wrote", jar_path, "classes:", len(class_pool), "bytes:", os.path.getsize(jar_path))

# Copy OCR models to app assets.
assets_src = os.path.join(PROJECT, "app", "assets")
with zipfile.ZipFile(os.path.join(AAR_DIR, "text-recognition-chinese-16.0.1.aar")) as zf:
    for name in zf.namelist():
        if not name.startswith("assets/mlkit-google-ocr-models/"):
            continue
        dst = os.path.join(assets_src, *name[len("assets/"):].split("/"))
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        with open(dst, "wb") as handle:
            handle.write(zf.read(name))
print("assets copied")

# Copy native OCR pipeline for both supported ABIs.
jni = os.path.join(PROJECT, "app", "jniLibs")
with zipfile.ZipFile(os.path.join(AAR_DIR, "text-recognition-bundled-common-17.0.0.aar")) as zf:
    for name in zf.namelist():
        if not name.startswith("jni/"):
            continue
        rel = name[len("jni/"):]
        if rel.startswith(("arm64-v8a/", "armeabi-v7a/")) and rel.endswith(".so"):
            dst = os.path.join(jni, *rel.split("/"))
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            with open(dst, "wb") as handle:
                handle.write(zf.read(name))
            print("native", rel, zf.getinfo(name).file_size)
