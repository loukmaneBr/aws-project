// Aulara CI/CD — the single pipeline that replaces the GitHub Actions workflows
// (ci, security, release, deploy, rollback) and adds the frontend (npm) build.
//
// Two modes:
//  - LOCAL (default): build, test, scan and image build with NO AWS connection; push/deploy only when the
//    PUSH_IMAGES / DEPLOY parameters are ticked.
//  - EKS session: the Jenkins controller created by terraform/session sets AULARA_ENV (dev|demo), ECR_REGISTRY
//    and STATE_BUCKET. Then push and deploy are always on, and Jenkins is the only path to ECR and EKS:
//      * images are tagged with the git commit (12 chars) and REUSED when ECR already holds that tag for all
//        nine images (a new session on the same commit skips build/test/scan/push and only deploys);
//      * an empty cluster gets the full initial deployment (scripts/aws/deploy-eks.sh: RDS init, overlay,
//        rollouts, ALB name); a running one gets a one-deployment-at-a-time rolling update.
//
// Agent requirements (see jenkins/): JDK 25, the Maven wrapper, Node 22, Docker, Trivy, gitleaks, and for the
// cloud stages aws-cli, kubectl, jq.

pipeline {
  agent any

  parameters {
    string(name: 'IMAGE_REGISTRY', defaultValue: '', description: 'Image registry prefix. Empty = ECR_REGISTRY of the EKS session controller, or local images only.')
    string(name: 'IMAGE_TAG', defaultValue: '', description: 'Image tag. Empty = content tag src-<hash of the image sources> (unchanged by infra/docs commits).')
    booleanParam(name: 'FORCE_REBUILD', defaultValue: false, description: 'Rebuild and push even if ECR already has the images for this tag.')
    booleanParam(name: 'FULL_DEPLOY', defaultValue: false, description: 'Re-apply the whole overlay with deploy-eks.sh even if the app runs (manifest/config changes, HTTPS once the certificate is ISSUED).')
    booleanParam(name: 'PUSH_IMAGES', defaultValue: false, description: 'LOCAL mode only: push to IMAGE_REGISTRY. Always on in an EKS session.')
    booleanParam(name: 'DEPLOY', defaultValue: false, description: 'LOCAL mode only: deploy to EKS. Always on in an EKS session.')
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
    REG = "${params.IMAGE_REGISTRY ?: (env.ECR_REGISTRY ?: '')}"
  }

  stages {
    stage('Rollback') {
      when { expression { params.ROLLBACK_TAG?.trim() } }
      steps {
        echo "Rollback requested: redeploying tag ${params.ROLLBACK_TAG}"
        sh '''
          set -euo pipefail
          ./scripts/aws/jenkins-kubeconfig.sh   # ServiceAccount token from SSM (LabRole is the nodes' identity)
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

    stage('Resolve images') {
      when { expression { !params.ROLLBACK_TAG?.trim() } }
      steps {
        script {
          // Content tag: a hash of everything that goes into the nine images (sources, build files). A commit
          // that only touches terraform/, scripts/, deploy/, jenkins/ or docs keeps the tag, so the images
          // already in ECR are reused (deploy in minutes) instead of rebuilding and re-testing all nine.
          env.TAG = params.IMAGE_TAG?.trim() ?: sh(returnStdout: true, script: '''
            l=$(git ls-tree -r HEAD -- Dockerfile pom.xml .mvn mvnw aulara-common aulara-frontend ${SERVICES} 2>/dev/null)
            if [ -n "$l" ]; then printf '%s' "$l" | sha1sum | cut -c1-12 | sed 's/^/src-/'; else echo "build-$BUILD_NUMBER"; fi
          ''').trim()
          def images = (env.SERVICES + ' frontend').split(' ')
          def missing = []
          for (img in images) {
            boolean present = false
            if (env.AULARA_ENV?.trim() && env.REG?.trim() && !params.FORCE_REBUILD) {
              present = sh(returnStatus: true, script: "aws ecr describe-images --region '${params.AWS_REGION}' --repository-name 'aulara-${img}' --image-ids 'imageTag=${env.TAG}' >/dev/null 2>&1") == 0
            }
            if (!present) { missing << img }
          }
          env.BUILD_LIST = missing.join(' ')
          echo(env.BUILD_LIST ? "Tag ${env.TAG}: to build ${env.BUILD_LIST}" : "Tag ${env.TAG}: all nine images already in ECR — reusing them (no rebuild)")
        }
      }
    }

    stage('Build & test (backend, JDK 25)') {
      when { expression { !params.ROLLBACK_TAG?.trim() && env.BUILD_LIST?.trim() } }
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
      when { expression { !params.ROLLBACK_TAG?.trim() && env.BUILD_LIST?.trim() } }
      steps {
        dir('aulara-frontend') {
          sh 'npm ci && npm run build'
        }
      }
    }

    stage('Security scans') {
      when { expression { !params.ROLLBACK_TAG?.trim() && env.BUILD_LIST?.trim() } }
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
      when { expression { !params.ROLLBACK_TAG?.trim() && env.BUILD_LIST?.trim() } }
      steps {
        sh '''
          set -euo pipefail
          prefix="${REG:+${REG}/}"
          for img in ${BUILD_LIST}; do
            if [ "$img" = frontend ]; then
              docker build -t "${prefix}aulara-frontend:${TAG}" ./aulara-frontend      # its own multi-stage image
            else
              docker build --build-arg SERVICE="${img}" -t "${prefix}aulara-${img}:${TAG}" .   # host jars from verify
            fi
          done
        '''
      }
    }

    stage('Scan images (Trivy)') {
      when { expression { !params.ROLLBACK_TAG?.trim() && env.BUILD_LIST?.trim() } }
      steps {
        // Non-blocking image scan (report HIGH/CRITICAL) — matches the release workflow's posture.
        sh '''
          set -euo pipefail
          prefix="${REG:+${REG}/}"
          for img in ${BUILD_LIST}; do
            trivy image --severity HIGH,CRITICAL --exit-code 0 --no-progress "${prefix}aulara-${img}:${TAG}"
          done
        '''
      }
    }

    stage('Push to ECR') {
      when { expression { !params.ROLLBACK_TAG?.trim() && env.BUILD_LIST?.trim() && (params.PUSH_IMAGES || env.AULARA_ENV?.trim()) } }
      steps {
        sh '''
          set -euo pipefail
          test -n "${REG}" || { echo "IMAGE_REGISTRY is required to push"; exit 1; }
          aws ecr get-login-password --region "${AWS_REGION}" | docker login --username AWS --password-stdin "${REG}"
          for img in ${BUILD_LIST}; do
            docker push "${REG}/aulara-${img}:${TAG}"
          done
        '''
      }
    }

    stage('Deploy to EKS') {
      when { expression { !params.ROLLBACK_TAG?.trim() && (params.DEPLOY || env.AULARA_ENV?.trim()) } }
      steps {
        sh '''
          set -euo pipefail
          test -n "${REG}" || { echo "IMAGE_REGISTRY is required to deploy"; exit 1; }
          # The first build of a session starts while Terraform and the add-ons are still being installed.
          # Waits for the cluster, then for its Jenkins token (written by install-cluster-addons.sh).
          ./scripts/aws/jenkins-kubeconfig.sh
          # Session shutdown in progress (scripts/aws/cleanup.sh sets this annotation): never deploy into a
          # namespace that is being drained and backed up.
          freeze=$(kubectl get namespace aulara -o go-template='{{range $k, $v := .metadata.annotations}}{{if eq $k "aulara.io/deploy-freeze"}}{{$v}}{{end}}{{end}}' 2>/dev/null || true)
          if [ -n "$freeze" ]; then echo "Deploy blocked: namespace aulara is frozen ($freeze)"; exit 1; fi
          # The Ingress needs the AWS Load Balancer Controller (scripts/aws/install-cluster-addons.sh): wait for it.
          for i in $(seq 1 60); do
            kubectl -n kube-system get deployment aws-load-balancer-controller >/dev/null 2>&1 && break
            echo "waiting for the AWS Load Balancer Controller (install-cluster-addons.sh) $i/60"; sleep 30
          done
          kubectl -n kube-system rollout status deployment/aws-load-balancer-controller --timeout=600s

          if [ "${FULL_DEPLOY:-false}" = true ] || ! kubectl -n aulara get deployment api-gateway >/dev/null 2>&1; then
            # Empty cluster (new session) or FULL_DEPLOY: apply the whole overlay. Infrastructure values come
            # from the Terraform states in S3, application secrets from SSM Parameter Store (/aulara/<env>/).
            echo "Full deployment of ${AULARA_ENV:-dev} with images ${REG}/*:${TAG}"
            IMAGE_TAG="${TAG}" TF_STATE_BUCKET="${STATE_BUCKET:?STATE_BUCKET is required for the initial deployment}" \
              SECRETS_SSM_PATH="/aulara/${AULARA_ENV:-dev}" HTTPS=auto \
              ./scripts/aws/deploy-eks.sh "${AULARA_ENV:-dev}"
          else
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
          fi
        '''
      }
    }
  }

  post {
    always {
      // Prune only dangling images to keep the agent clean.
      sh 'docker image prune -f || true'
    }
  }
}
