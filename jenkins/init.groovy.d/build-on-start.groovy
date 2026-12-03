// Builds the job `aulara` once Jenkins is fully up (session boot, scripts/aws/jenkins-reload-secrets.sh).
// SCM polling alone cannot recover when the previous build failed before checkout (e.g. a bad GitHub
// token): it has no revision to compare. ECR images of the current commit are reused, so a redundant build
// only redeploys. (JCasC queue() does not work: the saved queue is reloaded after it and discards it.)
import hudson.init.InitMilestone
import jenkins.model.Jenkins

Thread.start('aulara-build-on-start') {
  def j = Jenkins.get()
  while (j.initLevel != InitMilestone.COMPLETED) { sleep(2000) }
  sleep(15000)
  def job = j.getItemByFullName('aulara')
  if (job == null) { println('build-on-start: job aulara not found'); return }
  if (job.isBuilding() || job.isInQueue()) { println('build-on-start: aulara already running or queued'); return }
  job.scheduleBuild2(0)
  println('build-on-start: build of aulara scheduled')
}
