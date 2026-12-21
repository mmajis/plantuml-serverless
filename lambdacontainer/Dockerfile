FROM public.ecr.aws/lambda/java:25

# Fonts for rendering text in diagrams. Layout uses PlantUML's built-in Smetana engine,
# so no Graphviz binary is needed (docs/MODERNIZATION_PLAN.md, decision D3).
RUN dnf install -y fontconfig dejavu-sans-fonts && dnf clean all

# Function code and runtime dependencies from the Maven build (mvn package)
COPY target/classes ${LAMBDA_TASK_ROOT}
COPY target/dependency/* ${LAMBDA_TASK_ROOT}/lib/

# The handler is set per function in template.yml (ImageConfig.Command).
