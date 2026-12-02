package io.floci.aws.services.cloudwatch.logs;

import io.floci.aws.core.common.AwsArnUtils;
import io.floci.aws.services.iam.ResourcePolicyProvider;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Supplies the policies CloudWatch Logs holds to IAM policy evaluation, owned by the account the ARN names: a
 * destination's access policy, and the resource policies of that account in that Region, each naming the log resources
 * it governs. A call on another account's log resource is judged by them beside the caller's own policies, as AWS
 * judges it.
 */
@ApplicationScoped
public class CloudWatchLogsResourcePolicyProvider implements ResourcePolicyProvider {

    private final CloudWatchLogsService logs;
    private final CloudWatchLogsCrossAccountService crossAccount;
    private final ObjectMapper objectMapper;

    @Inject
    public CloudWatchLogsResourcePolicyProvider(CloudWatchLogsService logs,
                                                CloudWatchLogsCrossAccountService crossAccount,
                                                ObjectMapper objectMapper) {
        this.logs = logs;
        this.crossAccount = crossAccount;
        this.objectMapper = objectMapper;
    }

    @Override
    public List<ResourcePolicy> getResourcePolicies(String credentialScope, String resourceArn) {
        Optional<AwsArnUtils.Arn> parsed = ResourcePolicyProvider.regionalArn(resourceArn, "logs");
        if (parsed.isEmpty()) {
            return List.of();
        }
        String owner = parsed.get().accountId();
        List<ResourcePolicy> policies = new ArrayList<>(ResourcePolicyProvider.attached(objectMapper, resourceArn,
                crossAccount.storedDestinationPolicy(resourceArn).orElse(null)));
        logs.storedResourcePolicies(owner, parsed.get().region()).stream()
                .filter(policy -> !policy.isBlank())
                .forEach(policy -> policies.add(new ResourcePolicy(policy, owner)));
        return policies;
    }
}
