#!/usr/bin/env python3
"""Builds the package for the AWS Serverless Application Repository (SAR) in target/sar.

SAR takes .zip functions and layers but no container images. This repackages a finished container image
(see sar/Dockerfile) and generates target/sar/template.yaml from template.yml:

- The functions use the managed Java runtime, with the fonts in a layer.
- SAM creates the functions' roles. SAR hides applications that define their own roles from
  its search results by default.
- The metadata that SAR shows is added.

It also builds the image plantuml-serverless-sar:local, which has the package on a plain Lambda runtime,
for scripts/smoke-test.py. README.md describes how to publish the package.

Usage: scripts/build-sar.py [--version 1.0.0] [image]     (default image: plantuml-serverless:local)
Needs Docker and Python 3, nothing else.
"""
import argparse
import re
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUTPUT = ROOT / "target" / "sar"
TEST_IMAGE = "plantuml-serverless-sar:local"
REPOSITORY = "https://github.com/mmajis/plantuml-serverless"

FUNCTIONS = 8
RUNTIME = "java25"
FONTCONFIG_PATH = "/opt/fontconfig"

# Architectures in template.yml: x86_64
PLATFORM = "linux/amd64"

# Lambda's limit for a function's code and layers together, unzipped
MAX_UNZIPPED_BYTES = 250 * 1024 * 1024

HEADER = "# Generated from template.yml by scripts/build-sar.py. Do not edit.\n"

METADATA = """\
Metadata:
  AWS::ServerlessRepo::Application:
    Name: plantuml-serverless
    Description: >-
      Your own PlantUML server: a diagram rendering API (PNG, SVG, text) and a web editor on API Gateway and Lambda.
      Works with tools that take a PlantUML server URL.
    Author: mmajis
    SpdxLicenseId: GPL-3.0-only
    LicenseUrl: LICENSE.txt
    ReadmeUrl: README.md
    Labels: [plantuml, uml, diagrams, c4, diagram-as-code]
    HomePageUrl: {repository}
    SemanticVersion: {version}
    SourceCodeUrl: {repository}/tree/v{version}

"""

LAYER = """\
  # Fonts and the fontconfig library, which the Java runtime doesn't have. Licences are in /opt/licenses.
  FontsLayer:
    Type: AWS::Serverless::LayerVersion
    Properties:
      LayerName: !Sub "${AWS::StackName}-fonts"
      Description: Fonts and fontconfig for PlantUML
      ContentUri: layer
      CompatibleRuntimes: [%s]
      CompatibleArchitectures: [x86_64]
      RetentionPolicy: Delete

""" % RUNTIME


def replace(text, pattern, replacement, count):
    """Replaces a pattern that must occur exactly count times, so that template.yml can't drift unnoticed."""
    text, found = re.subn(pattern, replacement, text, flags=re.MULTILINE)
    if found != count:
        sys.exit("template.yml has changed: expected %d of this, found %d. Update build-sar.py.\n%s" % (
            count, found, pattern))
    return text


def sar_template(template, version):
    template = replace(template, r"\A", HEADER, 1)
    template = replace(template, r"^Parameters:\n",
                       lambda match: METADATA.format(repository=REPOSITORY, version=version) + match[0], 1)
    template = replace(template, r"^(    Architectures: \[x86_64\]\n)",
                       r"\1    Runtime: %s\n    Layers: [!Ref FontsLayer]\n" % RUNTIME, 1)
    template = replace(template, r"^(        PLANTUML_SECURITY_PROFILE: SANDBOX\n)",
                       r"\1        FONTCONFIG_PATH: %s\n" % FONTCONFIG_PATH, 1)
    # The shared role, up to the first function
    template = replace(template, r"^  # One role for all functions[^\n]*\n  FunctionRole:\n(?:    .*\n|\n)+",
                       lambda match: LAYER, 1)
    template = replace(template,
                       r"^      PackageType: Image\n"
                       r"      Role: !GetAtt FunctionRole\.Arn\n"
                       r"      ImageConfig:\n"
                       r"        Command: \[ \"([^\"]+)\" \]\n",
                       r"      CodeUri: code\n      Handler: \1\n", FUNCTIONS)
    template = replace(template,
                       r"^    Metadata:\n"
                       r"      DockerTag: .*\n"
                       r"      DockerContext: .*\n"
                       r"      Dockerfile: .*\n", "", FUNCTIONS)
    replace(template, r"Docker|FunctionRole|Image(?:Config|Uri)|PackageType", "", 0)
    return template


def docker_build(image, base_image, target, *arguments):
    subprocess.run(["docker", "build", "--file", str(ROOT / "sar" / "Dockerfile"), "--target", target,
                    "--platform", PLATFORM,
                    "--build-arg", "IMAGE=" + image,
                    "--build-arg", "BASE_IMAGE=" + base_image,
                    "--build-arg", "FONTCONFIG_PATH=" + FONTCONFIG_PATH,
                    *arguments, str(ROOT / "sar")], check=True)


def check_platform(image):
    """On an ARM computer, Docker builds ARM images by default. Their libraries would not load in the functions."""
    platform = subprocess.check_output(
        ["docker", "image", "inspect", "--format", "{{.Os}}/{{.Architecture}}", image], text=True).strip()
    if platform != PLATFORM:
        sys.exit("%s is for %s, but the functions run on %s. Build it with docker build --platform %s" % (
            image, platform, PLATFORM, PLATFORM))


def main():
    parser = argparse.ArgumentParser(description="Builds the package for the AWS Serverless Application Repository.")
    parser.add_argument("image", nargs="?", default="plantuml-serverless:local", help="container image to repackage")
    parser.add_argument("--version", default="0.0.0", help="semantic version to publish")
    options = parser.parse_args()
    if not re.fullmatch(r"\d+\.\d+\.\d+(-[0-9A-Za-z.-]+)?", options.version):
        parser.error("not a semantic version: " + options.version)

    check_platform(options.image)
    template = sar_template((ROOT / "template.yml").read_text(), options.version)
    base_image = re.search(r"^FROM (\S+)", (ROOT / "lambdacontainer" / "Dockerfile").read_text(), re.MULTILINE)[1]

    if OUTPUT.exists():
        shutil.rmtree(OUTPUT)
    docker_build(options.image, base_image, "package", "--output", "type=local,dest=" + str(OUTPUT))
    docker_build(options.image, base_image, "test", "--tag", TEST_IMAGE)

    (OUTPUT / "template.yaml").write_text(template)
    shutil.copy(ROOT / "LICENSE", OUTPUT / "LICENSE.txt")
    shutil.copy(ROOT / "sar" / "README.md", OUTPUT / "README.md")

    sizes = {name: sum(file.stat().st_size for file in (OUTPUT / name).rglob("*") if file.is_file())
             for name in ("code", "layer")}
    if sum(sizes.values()) > MAX_UNZIPPED_BYTES:
        sys.exit("code and layer are %d bytes, Lambda allows %d" % (sum(sizes.values()), MAX_UNZIPPED_BYTES))
    print("Version %s in %s: code %.1f MB, layer %.1f MB. Test image: %s" % (
        options.version, OUTPUT.relative_to(ROOT), sizes["code"] / 1e6, sizes["layer"] / 1e6, TEST_IMAGE))


if __name__ == "__main__":
    main()
