package am.ik.llmtoken.token;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import am.ik.llmtoken.GroupValidityProperties;
import am.ik.llmtoken.LlmTokenProperties;
import am.ik.llmtoken.token.TokenValidityPolicy.ValidityLimit;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TokenValidityPolicyTest {

	@Test
	void usesTheLongestBoundAmongTheUsersGroups() {
		TokenValidityPolicy policy = policy(Map.of("viewers", Duration.ofHours(8), "operators", Duration.ofHours(24),
				"auditors", Duration.ofHours(24)));

		ValidityLimit limit = policy.limitForGroups(List.of("viewers", "operators", "auditors", "unknown-group"));

		assertThat(limit.maxHours()).isEqualTo(24);
		assertThat(limit.limitingGroups()).containsExactlyInAnyOrder("operators", "auditors");
	}

	@Test
	void cannotIssueWithoutAConfiguredGroupAndClampsBoundsToTheGlobalRange() {
		assertThat(policy(Map.of()).limitForGroups(List.of("unknown-group")).maxHours()).isZero();
		assertThat(policy(Map.of("viewers", Duration.ofHours(8))).limitForGroups(List.of("unknown-group")).maxHours())
			.isZero();

		TokenValidityPolicy clamping = policy(Map.of("tiny", Duration.ZERO, "huge", Duration.ofDays(10_000)));
		assertThat(clamping.limitForGroups(List.of("tiny")).maxHours()).isEqualTo(1);
		assertThat(clamping.limitForGroups(List.of("huge")).maxHours()).isEqualTo(720);
		assertThat(clamping.limitForGroups(List.of("tiny")).limitingGroups()).containsExactly("tiny");
	}

	private TokenValidityPolicy policy(Map<String, Duration> bounds) {
		return new TokenValidityPolicy(new LlmTokenProperties(720, ""), new GroupValidityProperties("groups", bounds));
	}

}
