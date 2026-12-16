package jp.co.comona.s3download;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Options and the original, possibly unfinished path shared by listing and completion. */
final class ListArgument {
	private static final Pattern OPTION = Pattern.compile("^-i(?:\\s+|$)");
	private static final Pattern MISPLACED = Pattern.compile("\\s+-i(?:\\s|$)");

	final boolean ignoreCase;
	final String path;

	private ListArgument(boolean ignoreCase, String path) {
		this.ignoreCase = ignoreCase;
		this.path = path;
	}

	/** Parse options before removing quotes so that "-i" remains a literal name. */
	static ListArgument parse(String input) {
		Matcher option = OPTION.matcher(input);
		boolean ignoreCase = option.find();
		String path = ignoreCase ? input.substring(option.end()) : input;
		if (!path.startsWith("\"") && !path.startsWith("'")
				&& (path.startsWith("-") || MISPLACED.matcher(path).find())) {
			return null;
		}
		return new ListArgument(ignoreCase, path);
	}
}
