#!/usr/bin/env python3
"""Build a committed release branch locally and publish its five packages."""
import argparse
import getpass
import hashlib
import http.client
import json
import os
from pathlib import Path
import platform
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
from urllib.parse import quote
import zipfile

ROOT = Path(__file__).resolve().parent
DIST = ROOT / "dist"
TARGETS = {"arm64": "aarch64-apple-darwin", "x64": "x86_64-apple-darwin"}
SUFFIXES = {"android": "android.apk", "arm64": "macos-arm64.zip", "x64": "macos-x64.zip",
            "windows": "windows-x64.zip", "linux": "linux-x64.tar.gz"}
SECRETS = ("GHCR_USERNAME", "GHCR_TOKEN", "ANDROID_KEYSTORE", "ANDROID_KEY_ALIAS",
           "ANDROID_STORE_PASSWORD", "ANDROID_KEY_PASSWORD")


def require(ok, message):
    if not ok:
        raise ValueError(message)


def config():
    values = {}
    file = ROOT / ".env"
    if file.exists():
        for line in file.read_text(encoding="utf-8-sig").splitlines():
            name, sep, value = line.strip().removeprefix("export ").partition("=")
            name, value = name.strip(), value.strip()
            if sep and name in SECRETS:
                if len(value) >= 2 and value[0] == value[-1] and value[0] in "'\"":
                    value = value[1:-1]
                values[name] = value
    return {key: values.get(key) or os.getenv(key, "") for key in SECRETS}


def version_code(tag):
    require(re.fullmatch(r"v(0|[1-9][0-9]{0,3})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})", tag),
            "Нужна версия вида v1.0.1, minor и patch от 0 до 999.")
    major, minor, patch = map(int, tag[1:].split("."))
    code = major * 1_000_000 + minor * 1000 + patch
    require(1 <= code <= 2_100_000_000,
            f"Android versionCode для {tag} равен {code}. Допустимый диапазон от 1 до 2100000000.")
    return code


def run(*args, cwd=ROOT, extra=None, capture=False, stdout=None):
    env = {k: v for k, v in os.environ.items() if k not in SECRETS}
    env.update(extra or {})
    output = subprocess.run(args, cwd=cwd, env=env, check=True,
                            stdout=subprocess.PIPE if capture else stdout)
    if capture:
        return output.stdout.decode().strip()


def repository():
    url = run("git", "remote", "get-url", "origin", capture=True)
    match = re.fullmatch(r"(?:https://(?:[^/]+@)?github\.com/|git@github\.com:|ssh://git@github\.com/)"
                         r"([\w.-]+/[\w.-]+?)(?:\.git)?/?", url)
    require(match, "origin должен указывать на github.com/owner/repository.")
    return match[1]


def api(cfg, method, path, *, payload=None, file=None, optional=False):
    # No shell expansion, redirects or credentials in command-line arguments.
    host = "uploads.github.com" if file else "api.github.com"
    conn = http.client.HTTPSConnection(host, timeout=600)
    headers = {"Authorization": "Bearer " + cfg["GHCR_TOKEN"], "User-Agent": "SafePlusPlus-release",
               "Accept": "application/vnd.github+json", "X-GitHub-Api-Version": "2022-11-28"}
    try:
        if file:
            headers.update({"Content-Type": "application/octet-stream", "Content-Length": str(file.stat().st_size)})
            with file.open("rb") as stream:
                conn.request(method, path, stream, headers)
        else:
            headers["Content-Type"] = "application/json"
            conn.request(method, path, json.dumps(payload).encode() if payload else None, headers)
        response = conn.getresponse()
        raw = response.read()
        if response.status == 404 and optional:
            return None
        require(200 <= response.status < 300,
                f"GitHub {method} {path}: HTTP {response.status}. Проверьте права Contents: write и состояние релиза.")
        return json.loads(raw) if raw else {}
    finally:
        conn.close()


def check_remote(cfg, repo, tag, sha):
    require(cfg["GHCR_TOKEN"] and cfg["GHCR_USERNAME"], "Заполните GHCR_TOKEN и GHCR_USERNAME в .env.")
    require(re.fullmatch(r"[a-zA-Z0-9_]+", cfg["GHCR_TOKEN"]), "Проверьте формат GHCR_TOKEN.")
    require(api(cfg, "GET", "/user")["login"].casefold() == cfg["GHCR_USERNAME"].casefold(),
            "GHCR_USERNAME не совпадает с владельцем токена.")
    base = "/repos/" + repo
    ref = api(cfg, "GET", base + "/git/ref/heads/release")
    require(ref["object"]["sha"] == sha, "Локальный release отличается от GitHub. Синхронизируйте ветку.")
    for suffix in ("/git/ref/tags/", "/releases/tags/"):
        require(api(cfg, "GET", base + suffix + tag, optional=True) is None,
                f"Тег или релиз {tag} уже существует. Перезапись запрещена.")


def publish(cfg, repo, tag, sha, assets):
    check_remote(cfg, repo, tag, sha)
    base = "/repos/" + repo
    draft = api(cfg, "POST", base + "/releases", payload={
        "tag_name": tag, "name": f"Safe Plus Plus {tag}", "target_commitish": sha,
        "draft": True, "prerelease": False, "body": f"Сборка ветки release · {sha}\n\n"
        "Android APK · macOS Apple Silicon / Intel · Windows x64 · Linux x64\n\nSHA-256: SHA256SUMS.txt"})
    endpoint = base + "/releases/" + str(draft["id"])
    print("Черновик:", draft["html_url"], flush=True)
    for file in assets:
        print("Загрузка", file.name, flush=True)
        result = api(cfg, "POST", endpoint + "/assets?name=" + quote(file.name), file=file)
        require(result["state"] == "uploaded" and result["size"] == file.stat().st_size, "Ошибка загрузки файла.")
        if result.get("digest"):
            require(result["digest"] == "sha256:" + digest(file), "Контрольная сумма на GitHub отличается.")
    require(api(cfg, "GET", base + "/git/ref/heads/release")["object"]["sha"] == sha,
            "Ветка изменилась во время загрузки. Черновик оставлен для проверки.")
    # Create the tag at the exact source SHA. Never move an existing tag.
    api(cfg, "POST", base + "/git/refs", payload={"ref": "refs/tags/" + tag, "sha": sha})
    require(api(cfg, "GET", base + "/git/ref/tags/" + tag)["object"]["sha"] == sha, "Неверный коммит тега.")
    result = api(cfg, "PATCH", endpoint, payload={"draft": False})
    require(not result["draft"], "Релиз остался черновиком.")
    print("Опубликовано:", result["html_url"])


def key_path(cfg):
    key = Path(cfg["ANDROID_KEYSTORE"] or "~/.config/safepp/release.p12").expanduser()
    return ROOT / key, cfg["ANDROID_KEY_ALIAS"] or "safepp"


def init_key(cfg):
    key, alias = key_path(cfg)
    require(not key.exists(), "Ключ уже существует, перезапись запрещена.")
    key.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
    require(not key.resolve().is_relative_to(ROOT.resolve()), "Создавайте постоянный ключ вне репозитория.")
    run("keytool", "-genkeypair", "-keystore", key, "-alias", alias, "-storetype", "PKCS12",
        "-keyalg", "RSA", "-keysize", "3072", "-validity", "10000", "-dname", "CN=Safe Plus Plus")
    key.chmod(0o600)
    print("Сохраните резервную копию ключа и пароля отдельно:", key)


def sdk_path():
    for name in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        if os.getenv(name):
            return Path(os.environ[name]).expanduser()
    props = ROOT / "local.properties"
    if props.exists():
        for line in props.read_text().splitlines():
            if line.startswith("sdk.dir="):
                return Path(line.split("=", 1)[1].strip())
    return Path.home() / "Library/Android/sdk"


def preflight(cfg):
    issues = []
    if platform.system() != "Darwin":
        issues.append("Для двух сборок macOS запустите скрипт на Mac.")
    for tool in ("git", "cargo", "rustup", "clang", "lipo", "codesign", "sips", "ditto",
                 "docker", "java", "keytool", "make", "perl"):
        if not shutil.which(tool):
            issues.append("Не найден " + tool)
    if shutil.which("rustup"):
        have = run("rustup", "target", "list", "--installed", capture=True).split()
        missing = [target for target in TARGETS.values() if target not in have]
        if missing:
            issues.append("rustup target add " + " ".join(missing))
    if shutil.which("docker"):
        try:
            host = os.getenv("DOCKER_HOST")
            if not host or os.getenv("DOCKER_CONTEXT"):
                host = run("docker", "context", "inspect", "--format",
                           "{{.Endpoints.docker.Host}}", capture=True)
            if not host.startswith("unix://"):
                issues.append("Нужен локальный контекст Docker Desktop.")
            else:
                run("docker", "info", "--format", "{{.Architecture}}", capture=True)
        except subprocess.CalledProcessError:
            issues.append("Нет доступа к локальному Docker Desktop.")
    sdk = sdk_path()
    for path in ["platforms/android-37.0/android.jar", "build-tools/37.0.0/apksigner"]:
        if not (sdk / path).is_file():
            issues.append("Не найден " + str(sdk / path))
    if not key_path(cfg)[0].is_file():
        issues.append("Укажите ANDROID_KEYSTORE или создайте первый ключ через ./release.py --init-key")
    require(not issues, "\n".join(issues))


def snapshot(sha, work):
    with tempfile.TemporaryFile() as archive:
        run("git", "archive", "--format=tar", sha, stdout=archive)
        archive.seek(0)
        with tarfile.open(fileobj=archive) as tar:
            tar.extractall(work, filter="data")


def set_version(work, version):
    for name, prefix in [("Cargo.toml", r"\[package\]\nname = \"safe-plus-plus\"\n"),
                         ("Cargo.lock", r'\[\[package\]\]\nname = "safe-plus-plus"\n')]:
        path = work / "desktop" / name
        text, count = re.subn(f'({prefix}version = ")[^"]+"', lambda m: m[1]+version+'"', path.read_text())
        require(count == 1, f"Не удалось задать версию в {name}")
        path.write_text(text)


def android(work, cfg, tag, out):
    sdk = sdk_path()
    signer = sdk / "build-tools/37.0.0/apksigner"
    key, alias = key_path(cfg)
    store = cfg["ANDROID_STORE_PASSWORD"] or getpass.getpass("Пароль Android keystore: ")
    signing = {"SPP_STORE": store, "SPP_KEY": cfg["ANDROID_KEY_PASSWORD"] or store}
    run("keytool", "-list", "-keystore", key, "-alias", alias, "-storepass:env", "SPP_STORE",
        extra=signing, capture=True)
    # Run all enabled JVM test variants, even when release has no test task.
    run("./gradlew", "--no-daemon", ":app:test", ":app:assembleRelease",
        "-PreleaseVersionName=" + tag[1:], f"-PreleaseVersionCode={version_code(tag)}",
        cwd=work, extra={"ANDROID_HOME": str(sdk), "ANDROID_SDK_ROOT": str(sdk)})
    src = work / "app/build/outputs/apk/release/app-release-unsigned.apk"
    run(signer, "sign", "--ks", key, "--ks-key-alias", alias, "--ks-pass", "env:SPP_STORE",
        "--key-pass", "env:SPP_KEY", "--out", out, src, extra=signing)
    run(signer, "verify", "--verbose", out)


def mac(work, tag, outputs):
    env = {"RELEASE_VERSION": tag[1:], "RELEASE_CODE": str(version_code(tag)),
           "CARGO_TARGET_DIR": str(DIST / "cargo-cache")}
    run("cargo", "test", "--locked", cwd=work / "desktop", extra=env)
    for arch, target in TARGETS.items():
        run("bash", "package-macos.sh", target, cwd=work / "desktop", extra=env)
        bundle = work / "desktop/dist" / target / "Safe Plus Plus.app"
        run("lipo", "-verify_arch", "arm64" if arch == "arm64" else "x86_64",
            bundle / "Contents/MacOS/safe-plus-plus")
        run("ditto", "-c", "-k", "--keepParent", bundle, outputs[arch])


def cross(work, outputs):
    dest = work.parent / "cross"
    run("docker", "build", "--platform=linux/amd64", "--output", f"type=local,dest={dest}",
        "-f", "tools/release/Dockerfile", ".", cwd=work, extra={"DOCKER_BUILDKIT": "1", "BUILDX_BUILDER": ""})
    with tarfile.open(outputs["linux"], "w:gz") as tar:
        tar.add(dest / "linux/safe-plus-plus", arcname="safe-plus-plus")
    with zipfile.ZipFile(outputs["windows"], "w", zipfile.ZIP_DEFLATED) as z:
        for path in sorted((dest / "windows").iterdir()):
            z.write(path, path.name)
        require("safe-plus-plus.exe" in z.namelist(), "Нет Windows EXE.")


def digest(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


def build(cfg, tag, sha):
    DIST.mkdir(exist_ok=True)
    final = DIST / tag
    require(not final.exists(), f"Каталог {final} уже существует. Переместите его перед пересборкой.")
    with tempfile.TemporaryDirectory(dir=DIST) as temp:
        work = Path(temp) / "source"
        out = Path(temp) / "out"
        out.mkdir()
        snapshot(sha, work)
        set_version(work, tag[1:])
        paths = {k: out / f"SafePlusPlus-{tag}-{name}" for k, name in SUFFIXES.items()}
        android(work, cfg, tag, paths["android"])
        mac(work, tag, paths)
        cross(work, paths)
        checks = "".join(f"{digest(path)}  {path.name}\n" for path in paths.values())
        (out / "SHA256SUMS.txt").write_text(checks)
        (out / "commit.txt").write_text(sha + "\n")
        out.rename(final)
    print("Сборка завершена:", final)


def assets_for(tag, sha):
    folder = DIST / tag
    require((folder / "commit.txt").read_text().strip() == sha, "Сборка не соответствует коммиту release.")
    checks = folder / "SHA256SUMS.txt"
    expected = {f"SafePlusPlus-{tag}-{suffix}" for suffix in SUFFIXES.values()}
    require(not checks.is_symlink(), "Неверный файл контрольных сумм.")
    assets = []
    for line in checks.read_text().splitlines():
        checksum, name = line.split("  ", 1)
        require(name in expected, "Неверное или повторяющееся имя файла.")
        expected.remove(name)
        path = folder / name
        require(path.is_file() and not path.is_symlink() and path.stat().st_size and digest(path) == checksum,
                "Файл изменён: "+name)
        assets.append(path)
    require(not expected, "Не хватает сборок.")
    return [*assets, checks]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("version", nargs="?")
    mode = parser.add_mutually_exclusive_group()
    for flag in ("dry-run", "check", "init-key", "build-only", "publish-only"):
        mode.add_argument("--"+flag, action="store_true")
    args = parser.parse_args()
    cfg = config()
    if args.init_key:
        return init_key(cfg)
    if args.check:
        require(cfg["GHCR_TOKEN"] and cfg["GHCR_USERNAME"], "Заполните GHCR_TOKEN и GHCR_USERNAME.")
        preflight(cfg)
        print("Инструменты доступны.")
        return
    tag = args.version or ""
    code = version_code(tag)
    print(f"{tag} · Android versionCode {code} · macOS arm64/x64 · Windows x64 · Linux x64", flush=True)
    branches = run("git","for-each-ref","--format=%(refname)","refs/heads/release","refs/remotes/origin/release",capture=True).splitlines()
    ref = next((r for r in ("refs/heads/release","refs/remotes/origin/release") if r in branches),None)
    if args.dry_run:
        print("GitHub:",repository(), "· ветка:",ref or "release пока отсутствует")
        print("Режим проверки. Сборка и публикация отключены.")
        return
    require(ref, "Нет ветки release. Создайте её или выполните git fetch origin release.")
    sha = run("git","rev-parse","--verify",ref+"^{commit}",capture=True)
    print("Исходники:",ref,sha,flush=True)
    if not args.publish_only:
        require(not (DIST / tag).exists(), "Каталог сборки уже существует. Для публикации используйте --publish-only.")
        preflight(cfg)
    if not args.build_only:
        repo = repository()
        check_remote(cfg, repo, tag, sha)
    if not args.publish_only:
        build(cfg,tag,sha)
    assets = assets_for(tag,sha)
    if not args.build_only:
        publish(cfg, repo, tag, sha, assets)


if __name__ == "__main__":
    if sys.version_info < (3, 12):
        sys.exit("Требуется Python 3.12 или новее.")
    try:
        main()
    except (OSError,ValueError,subprocess.CalledProcessError,http.client.HTTPException,KeyError) as error:
        sys.exit(f"Ошибка: {error}")
