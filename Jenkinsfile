// Aulara CI/CD — the single pipeline that replaces the GitHub Actions workflows
// (ci, security, release, deploy, rollback) and adds the frontend (npm) build.
//
// Local vs cloud: push/deploy are OFF by default and gated behind parameters, so the whole pipeline
// (build, test, security, image build, Trivy scan) runs with NO AWS connection. On EKS, flip
// PUSH_IMAGES/DEPLOY and set IMAGE_REGISTRY to the ECR registry.
//
// Agent requirements (see jenkins/ for a local setup): JDK 25, the Maven wrapper, Node 22, Docker,
// Trivy, gitleaks, and (for the cloud stages) aws-cli + kubectl.

pipeline {
  agent any

  parameters {
    string(name: 'IMAGE_REGISTRY', defaultValue: '', description: 'Image registry prefix, e.g. <acct>.dkr.ecr.us-east-1.amazonaws.com. Empty = local images only.')
    string(name: 'IMAGE_TAG', defaultValue: '', description: 'Image tag. Empty = build number.')
    booleanParam(name: 'PUSH_IMAGES', defaultValue: false, description: 'Push images to IMAGE_REGISTRY (ECR). Requires aws-cli + creds on the agent.')
    booleanParam(name: 'DEPLOY', defaultValue: false, description: 'Deploy to EKS (helm/kubectl) after push. Requires kubectl context.')
    string(name: 'ROLLBACK_TAG', defaultValue: '', description: 'If set, redeploy this previously-good image tag instead of building.')
    string(name: 'AWS_REGION', defaultValue: 'us-east-1', description: 'AWS region for ECR/EKS.')
    string(name: 'EKS_CLUSTER', defaultValue: 'aulara', description: 'EKS cluster name for the deploy stage.')
  }

  options {
    timestamps()
    disableConcurrentBuilds()
    buildDiscarder(logRotator(numToKeepStr: '20'))
  }

  environment {
    // The services that are deployed on Kubernetes (config-server/discovery-server are replaced by
    // K8s DNS + ConfigMaps and are not built here).
    SERVICES = 'api-gateway organization-service user-service course-service session-service subscription-service payment-service notification-service'
    TAG = "${params.IMAGE_TAG ?: env.BUILD_NUMBER}"
    REG = "${params.IMAGE_REGISTRY}"
  }

  stages {
    stage('Rollback') {
      when { expression { params.ROLLBACK_TAG?.trim() } }
      steps {
        echo "Rollback requested: redeploying tag ${params.ROLLBACK_TAG}"
        sh '''
          set -euo pipefail
          aws eks update-kubeconfig --name "${EKS_CLUSTER}" --region "${AWS_REGION}"
          # Session shutdown in progress (scripts/aws/cleanup.sh sets this annotation): never deploy into a
          # namespace that is being drained and backed up.
          freeze=$(kubectl get namespace aulara -o go-template='{{range $k, $v := .metadata.annotations}}{{if eq $k "aulara.io/deploy-freeze"}}{{$v}}{{end}}{{end}}' 2>/dev/null || true)
          if [ -n "$freeze" ]; then echo "Deploy blocked: namespace aulara is frozen ($freeze)"; exit 1; fi
          # One deployment at a time: at most one surge pod exists at any moment (capacity, see AWS_ARCHITECTURE §8).
          for svc in ${SERVICES}; do
            kubectl -n aulara set image deployment/${svc} app=${REG}/aulara-${svc}:${ROLLBACK_TAG} || true
            kubectl -n aulara rollout status deployment/${svc} --timeout=180s
          done
          kubectl -n aulara set image deployment/frontend frontend=${REG}/aulara-frontend:${ROLLBACK_TAG} || true
          kubectl -n aulara rollout status deployment/frontend --timeout=180s
        '''
      }
    }

    stage('Build & test (backend, JDK 25)') {
      when { expression { !params.ROLLBACK_TAG?.trim() } }
      steps {
        // ./mvnw verify runs the full suite, including the @Tag("tenant-isolation") and
        // @Tag("failure-mode") quality-gate tests that GitHub Actions ran as separate required checks.
        sh './mvnw -B --no-transfer-progress verify'
      }
      post {
        always { junit allowEmptyResults: true, testResults: '**/target/surefire-reports/*.xml' }
      }
    }

    stage('Build frontend (npm)') {
      when { expression { !params.ROLLBACK_TAG?.trim() } }
      steps {
        dir('aulara-frontend') {
          sh 'npm ci && npm run build'
        }
      }
    }

    stage('Security scans') {
      when { expression { !params.ROLLBACK_TAG?.trim() } }
      parallel {
        stage('Trivy filesystem (deps)') {
          steps {
            // Fail only on fixable CRITICAL (same gate as the old security.yml).
            sh 'trivy fs --scanners vuln --severity CRITICAL --ignore-unfixed --exit-code 1 --no-progress .'
          }
        }
        stage('Secret scan (gitleaks)') {
          steps {
            sh 'gitleaks detect --source . --redact --no-banner'
          }
        }
      }
    }

    stage('Build images') {
      when { expression { !params.ROLLBACK_TAG?.trim() } }
      steps {
        sh '''
          set -euo pipefail
          prefix="${REG:+${REG}/}"
          # Backend: one parameterized image per service (host jars already built by verify).
          for svc in ${SERVICES}; do
            docker build --build-arg SERVICE="${svc}" -t "${prefix}aulara-${svc}:${TAG}" .
          done
          # Frontend: its own multi-stage image.
          docker build -t "${prefix}aulara-frontend:${TAG}" ./aulara-frontend
        '''
      }
    }

    stage('Scan images (Trivy)') {
      when { expression { !params.ROLLBACK_TAG?.trim() } }
      steps {
        // Non-blocking image scan (report HIGH/CRITICAL) — matches the release workflow's posture.
        sh '''
          set -euo pipefail
          prefix="${REG:+${REG}/}"
          for svc in ${SERVICES} frontend; do
            trivy image --severity HIGH,CRITICAL --exit-code 0 --no-progress "${prefix}aulara-${svc}:${TAG}"
          done
        '''
      }
    }

    stage('Push to ECR') {
      when { allOf { expression { params.PUSH_IMAGES }; expression { !params.ROLLBACK_TAG?.trim() } } }
      steps {
        sh '''
          set -euo pipefail
          test -n "${REG}" || { echo "IMAGE_REGISTRY is required to push"; exit 1; }
          aws ecr get-login-password --region "${AWS_REGION}" | docker login --username AWS --password-stdin "${REG}"
          for svc in ${SERVICES} frontend; do
            docker push "${REG}/aulara-${svc}:${TAG}"
          done
        '''
      }
    }

    stage('Deploy to EKS') {
      when { allOf { expression { params.DEPLOY }; expression { !params.ROLLBACK_TAG?.trim() } } }
      steps {
        sh '''
          set -euo pipefail
          aws eks update-kubeconfig --name "${EKS_CLUSTER}" --region "${AWS_REGION}"
          # Session shutdown in progress (scripts/aws/cleanup.sh sets this annotation): never deploy into a
          # namespace that is being drained and backed up.
          freeze=$(kubectl get namespace aulara -o go-template='{{range $k, $v := .metadata.annotations}}{{if eq $k "aulara.io/deploy-freeze"}}{{$v}}{{end}}{{end}}' 2>/dev/null || true)
          if [ -n "$freeze" ]; then echo "Deploy blocked: namespace aulara is frozen ($freeze)"; exit 1; fi
          # One deployment at a time: at most one surge pod exists at any moment (capacity, see AWS_ARCHITECTURE §8).
          for svc in ${SERVICES}; do
            kubectl -n aulara set image deployment/${svc} app=${REG}/aulara-${svc}:${TAG}
            kubectl -n aulara rollout status deployment/${svc} --timeout=240s
          done
          kubectl -n aulara set image deployment/frontend frontend=${REG}/aulara-frontend:${TAG}
          kubectl -n aulara rollout status deployment/frontend --timeout=240s
          # The ALB is re-created every session: show its DNS name for the Namecheap CNAME.
          alb=$(kubectl -n aulara get ingress aulara -o jsonpath='{.status.loadBalancer.ingress[0].hostname}' 2>/dev/null || true)
          echo "ALB DNS name: ${alb:-<not ready>}  -> Namecheap CNAME <app_subdomain> must point to it"
        '''
      }
    }
  }

  post {
    always {
      // Prune only images from this build to keep the agent clean (local runs).
      sh 'docker image prune -f || true'
    }
  }
}
