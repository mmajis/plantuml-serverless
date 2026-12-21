# Lambda Java 25 base image (Amazon Linux 2023), pinned by digest. Dependabot updates the digest.
FROM public.ecr.aws/lambda/java:25@sha256:024102c5f0913df8eb790d93e29af8287f3ad3676c31667df6a513e9fc3c73ef

# Fonts for rendering text in diagrams. Layout uses PlantUML's built-in Smetana engine,
# so no Graphviz binary is needed (docs/MODERNIZATION_PLAN.md, decision D3).
# The base image locks its package repositories to the Amazon Linux release it was built from.
# --releasever=latest applies security fixes that AWS has published since then.
RUN dnf upgrade -y --releasever=latest \
 && dnf install -y --releasever=latest fontconfig dejavu-sans-fonts \
 && dnf clean all

# Function code and runtime dependencies from the Maven build (./mvnw package)
COPY target/classes ${LAMBDA_TASK_ROOT}
COPY target/dependency/* ${LAMBDA_TASK_ROOT}/lib/

# The handler is set per function in template.yml (ImageConfig.Command).
