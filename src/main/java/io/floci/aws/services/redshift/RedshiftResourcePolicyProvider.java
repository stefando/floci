package io.floci.aws.services.redshift;

import io.floci.aws.services.iam.ResourcePolicyProvider;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

/**
 * Supplies the resource policy of a provisioned Redshift cluster to IAM policy evaluation, owned by the account its ARN
 * names: the policy that authorizes the integrations made into it. A call on another account's cluster is judged by it
 * beside the caller's own policies, as AWS judges it.
 */
@ApplicationScoped
public class RedshiftResourcePolicyProvider implements ResourcePolicyProvider {

    private final RedshiftService redshift;
    private final ObjectMapper objectMapper;

    @Inject
    public RedshiftResourcePolicyProvider(RedshiftService redshift, ObjectMapper objectMapper) {
        this.redshift = redshift;
        this.objectMapper = objectMapper;
    }

    @Override
    public List<ResourcePolicy> getResourcePolicies(String credentialScope, String resourceArn) {
        return ResourcePolicyProvider.regionalArn(resourceArn, "redshift").isEmpty() ? List.of()
                : ResourcePolicyProvider.attached(objectMapper, resourceArn,
                        redshift.storedClusterPolicy(resourceArn).orElse(null));
    }
}
