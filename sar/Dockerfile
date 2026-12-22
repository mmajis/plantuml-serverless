# Packages the service for the AWS Serverless Application Repository (SAR), which takes .zip functions and
# layers but no container images. scripts/build-sar.py runs this and sets the build arguments.
#
# Everything comes from the finished container image (lambdacontainer/Dockerfile), so the SAR package has the
# same code, libraries and fonts that CI has tested and scanned for vulnerabilities.

# The container image to repackage
ARG IMAGE
# The Lambda base image that lambdacontainer/Dockerfile uses, without our changes
ARG BASE_IMAGE

FROM ${IMAGE} AS collect
# code/ becomes /var/task and layer/ becomes /opt in the functions.
#
# Lambda's Java runtime has no fonts and no fontconfig, and Java can't draw text without them. The layer has both,
# with every library that fontconfig needs except glibc. AWS doesn't document which system libraries the runtime
# has, so the layer doesn't count on any others. /opt/lib comes last on Lambda's library path: where the
# runtime has a library of its own, that one is used.
RUN set -euo pipefail; shopt -s globstar; \
    mkdir -p /package/code /package/layer/{lib,fontconfig/conf.d,licenses}; \
    cp -r "${LAMBDA_TASK_ROOT}"/. /package/code/; \
    cd /package/layer; \
    \
    ldd /usr/lib64/libfontconfig.so.1 | awk '$2 == "=>" {print $3}' > /tmp/libraries; \
    echo /usr/lib64/libfontconfig.so.1 >> /tmp/libraries; \
    for library in $(cat /tmp/libraries); do \
      package=$(rpm -qf --qf '%{NAME}\n' "$(readlink -f "${library}")"); \
      if [ "${package}" != glibc ]; then \
        cp -L "${library}" lib/; \
        echo "${package}" >> /tmp/packages; \
      fi; \
    done; \
    \
    cp -r /usr/share/fonts fonts; \
    rpm -qa --qf '%{NAME}\n' '*font*' >> /tmp/packages; \
    \
    cp -L /etc/fonts/conf.d/*.conf fontconfig/conf.d/; \
    cp /etc/fonts/local.conf fontconfig/; \
    sed -e '/<dir[ >]/d' -e '/<cachedir[ >]/d' \
        -e 's|^</fontconfig>|<dir>/opt/fonts</dir>\n<cachedir>/tmp/fontconfig</cachedir>\n</fontconfig>|' \
        /etc/fonts/fonts.conf > fontconfig/fonts.conf; \
    \
    for package in $(sort -u /tmp/packages); do \
      rpm -q --qf '%{NAME} %{VERSION}-%{RELEASE}\n  License: %{LICENSE}\n  %{URL}\n' "${package}" >> licenses/PACKAGES; \
      if [ -d "/usr/share/licenses/${package}" ]; then cp -r "/usr/share/licenses/${package}" licenses/; fi; \
    done; \
    chmod -R a+rX /package

# What build-sar.py exports to target/sar
FROM scratch AS package
COPY --from=collect /package/ /

# The package on a plain Lambda runtime, for scripts/smoke-test.py. The base image has more system libraries than the
# runtime may have, so the ones that the layer brings are removed: this shows that the layer is complete.
FROM ${BASE_IMAGE} AS test
ARG FONTCONFIG_PATH
ENV FONTCONFIG_PATH=${FONTCONFIG_PATH}
COPY --from=package /code/ ${LAMBDA_TASK_ROOT}/
COPY --from=package /layer/ /opt/
RUN for library in /opt/lib/*; do rm -f "/usr/lib64/${library##*/}"; done
