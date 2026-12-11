package am.ik.llmtoken.exchange;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ClaimMatcherTest {

	private final ClaimMatcher matcher = new ClaimMatcher();

	@Test
	void globDoesNotCrossSlash() {
		assertThat(this.matcher.matches(BoundClaimsType.GLOB, "repo:making/*:ref:refs/heads/main",
				"repo:making/repo:ref:refs/heads/main"))
			.isTrue();
		assertThat(this.matcher.matches(BoundClaimsType.GLOB, "repo:making/*:ref:refs/heads/main",
				"repo:making/a/b:ref:refs/heads/main"))
			.isFalse();
		assertThat(this.matcher.matches(BoundClaimsType.GLOB, "repo:making@*/*:ref:refs/heads/main",
				"repo:making@github.example.com/repo:ref:refs/heads/main"))
			.isTrue();
	}

	@Test
	void stringMatchesExactly() {
		assertThat(this.matcher.matches(BoundClaimsType.STRING, "refs/heads/main", "refs/heads/main")).isTrue();
		assertThat(this.matcher.matches(BoundClaimsType.STRING, "refs/heads/main", "refs/heads/develop")).isFalse();
	}

}
