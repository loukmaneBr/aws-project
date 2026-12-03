# Local Jenkins controller for validating/running the Aulara Jenkinsfile.
# Ships the Pipeline plugins (incl. the declarative linter) with the setup wizard off and security
# disabled (LOCAL ONLY — see init.groovy.d). The docker CLI is included so pipeline image builds can
# use the mounted host Docker socket. For a real end-to-end run the agent also needs JDK 25, Node 22,
# Trivy and gitleaks (see README) — not required for linting.
FROM jenkins/jenkins:lts-jdk21

USER root
RUN apt-get update \
 && apt-get install -y --no-install-recommends docker-cli docker-buildx curl ca-certificates \
 && rm -rf /var/lib/apt/lists/*
USER jenkins

COPY plugins.txt /usr/share/jenkins/ref/plugins.txt
RUN jenkins-plugin-cli -f /usr/share/jenkins/ref/plugins.txt
COPY init.groovy.d/ /usr/share/jenkins/ref/init.groovy.d/

ENV JAVA_OPTS="-Djenkins.install.runSetupWizard=false"
