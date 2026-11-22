FROM alpine:3.22
RUN apk add --no-cache git
COPY README.md /fixture-repository/README.md
COPY fixture.sh /fixture.sh
RUN sed -i 's/\r$//' /fixture.sh /fixture-repository/README.md \
    && git -C /fixture-repository init --initial-branch=main \
    && git -C /fixture-repository add README.md \
    && git -C /fixture-repository -c user.name="AgentControl Fixture" -c user.email=fixture@agentcontrol.invalid commit -m "Create example repository"
USER 65534:65534
ENTRYPOINT ["/bin/sh", "/fixture.sh"]
