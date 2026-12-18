package jp.co.comona.s3download;

/** Matches one path component without changing the spelling of an S3 key. */
final class NameMatcher {
	final String pattern;
	final boolean ignoreCase;
	final boolean directoryOnly;
	private final int star;

	NameMatcher(String pattern, boolean ignoreCase, boolean directoryOnly) {
		this.pattern = pattern;
		this.ignoreCase = ignoreCase;
		this.directoryOnly = directoryOnly;
		star = pattern.indexOf('*');
	}

	boolean isWildcard() {
		return star >= 0;
	}

	/** Match a literal name or a single wildcard, including an empty expansion. */
	boolean matches(String name) {
		if (!isWildcard()) {
			return ignoreCase ? pattern.equalsIgnoreCase(name) : pattern.equals(name);
		}
		int suffix = pattern.length() - star - 1;
		// The two literal parts must not overlap in short names.
		return name.length() >= star + suffix
				&& name.regionMatches(ignoreCase, 0, pattern, 0, star)
				&& name.regionMatches(ignoreCase, name.length() - suffix, pattern, star + 1, suffix);
	}
}
