// LOCAL ONLY: disable auth so the declarative linter / pipeline can be exercised without the setup
// wizard. Never use this image in a shared or internet-reachable environment.
import jenkins.model.Jenkins
import hudson.security.AuthorizationStrategy
import hudson.security.SecurityRealm

def j = Jenkins.get()
j.setSecurityRealm(SecurityRealm.NO_AUTHENTICATION)
j.setAuthorizationStrategy(AuthorizationStrategy.UNSECURED)
j.save()
