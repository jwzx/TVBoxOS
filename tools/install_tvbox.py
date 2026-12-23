"""通过 ADB 覆盖安装 TVBox。仅在 Android 4.4 上先停止旧任务。"""

import argparse
import subprocess
from pathlib import Path


PACKAGE = "com.github.tvbox.osc.jun"


def install(adb, apk, aapt):
    # 在停止旧任务前核对包名。签名和版本限制仍由系统安装器执行。
    metadata = subprocess.check_output([aapt, "dump", "badging", str(apk)])
    if not metadata.startswith(f"package: name='{PACKAGE}'".encode()):
        raise ValueError("安装包与 TVBox 包名不匹配")

    def shell(*args):
        return subprocess.check_output([*adb, "shell", *args], text=True).strip()

    sdk = int(shell("getprop", "ro.build.version.sdk"))
    if sdk in (19, 20) and shell("pm", "path", PACKAGE).startswith("package:"):
        # 直接替换前台应用时，KitKat 可能在包信息暂不可用时恢复旧设置页。
        print("Android 4.4 覆盖安装前停止 TVBox，保留应用数据。", flush=True)
        result = shell("am", "force-stop", PACKAGE)
        if result:
            raise RuntimeError(result)

    # 等安装器返回后再确认包已就绪。失败时不卸载、不清数据、不启动旧页面。
    output = subprocess.check_output([*adb, "install", "-r", str(apk)], text=True)
    if "Success" not in output.split():
        raise RuntimeError(output)
    if not shell("pm", "path", PACKAGE).startswith("package:"):
        raise RuntimeError("未确认 TVBox 已安装，请检查设备和 APK 包名")
    print("TVBox 安装成功")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path, help="TVBox 安装包路径")
    parser.add_argument("--adb", default="adb", help="ADB 可执行文件路径")
    parser.add_argument("--aapt", default="aapt", help="Android SDK Build Tools 中的 aapt 路径")
    parser.add_argument("-s", "--serial", help="指定目标设备序列号")
    options = parser.parse_args()
    command = [options.adb]
    if options.serial:
        command += ["-s", options.serial]
    install(command, options.apk, options.aapt)
