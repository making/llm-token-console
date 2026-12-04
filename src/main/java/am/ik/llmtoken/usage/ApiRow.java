package am.ik.llmtoken.usage;

/**
 * One API's requests over a page's range or window: {@code anthropic}, {@code openai},
 * ...
 */
public record ApiRow(String api, long requests) {

}
