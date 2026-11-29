package com.java.ai.cli.version;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.java.ai.cli.json.JsonParser;

/**
 * Registry of {@link VersionProfile}s plus the rules that apply to every
 * product, registered or not.
 *
 * <h2>Subject detection</h2> The product a question asks about is the subject
 * phrase, not the first product name that appears anywhere. "spring boot latest
 * version for java 21" is about Spring Boot; "pandas latest version python" is
 * about pandas; "windows terminal latest version" is about Windows Terminal, not
 * Windows. The subject phrase is taken, in order of preference, from:
 * <ol>
 * <li>"version/release of X";</li>
 * <li>the words before the first intent keyword (latest, version, ...);</li>
 * <li>the words between two intent keywords ("latest <b>java</b> version");</li>
 * <li>the words after the last intent keyword ("latest <b>jdk</b>").</li>
 * </ol>
 * The phrase is cut at the first preposition ("for", "with", "in", ...), filler
 * words are dropped, and a profile is chosen only if its name covers the whole
 * remaining phrase (version numbers and the profile's extra words are allowed).
 * Otherwise the subject is an unregistered product handled by the generic rules.
 *
 * <h2>Generic rules</h2>
 * <ul>
 * <li>{@link #isVersionScopedUrl(String)}: a URL whose path pins a release line
 * (".../24/", ".../3.12/", ".../v2.1.0", ".../24all-relnotes.html") speaks only
 * for that line.</li>
 * <li>{@link #isPlausiblyOfficial(String, VersionSubject)}: for an unregistered
 * product, the product's own domain (rust-lang.org, pandas.pydata.org), its
 * GitHub repository, or its package-registry page.</li>
 * </ul>
 */
public final class VersionProfiles {

	public static final String RESOURCE = "version-profiles.json";

	private static final Pattern INTENT = Pattern.compile("\\b(?:latest|current|newest|most\\s+recent|stable|version|versions|release|releases|released|lts|edition|build|update|updates|ga)\\b");
	private static final Pattern OF_SUBJECT = Pattern.compile("\\b(?:version|versions|release|releases|edition|build|update)\\s+of\\s+(.+)$");
	private static final Pattern PREPOSITION = Pattern
			.compile("\\b(?:for|with|in|on|using|under|via|compatible|supporting|supports|support|vs|versus|that|which|when|now|today|as|by|from|to|and|or|available)\\b");
	private static final Set<String> FILLER = Set.of("what", "whats", "what's", "is", "are", "was", "the", "a", "an", "which", "tell", "me", "please", "find", "out", "search", "show", "give", "check",
			"about", "official", "right", "currently", "know", "i", "want", "can", "you", "do", "does", "its", "it's", "of", "deep", "web", "online", "programming", "language", "lang",
			"framework", "platform", "runtime", "software", "sdk", "toolkit", "tool", "library", "package", "os", "operating", "system", "number", "info", "information", "new",
			// Words search queries add around the product ("current JDK feature release notes").
			"feature", "notes", "download", "downloads", "source", "sources", "long", "term", "general", "availability", "highlights", "announcement", "page", "site", "most", "recent");
	private static final Pattern NUMERIC_TOKEN = Pattern.compile("^v?\\d+(?:\\.\\d+)*[a-z]?\\d?$");
	private static final Pattern PURE_VERSION_SEGMENT = Pattern.compile("^v?\\d{1,3}(?:[._-]\\d{1,4}){0,3}$");
	private static final Pattern RELNOTES_SEGMENT = Pattern.compile("^(?:jdk-?)?\\d{1,2}(?:[._-]\\d+)*u?(?:all)?-?(?:relnotes?|release-?notes?)(?:-issues)?$");
	private static final Pattern YEAR_SEGMENT = Pattern.compile("^(?:19|20)\\d{2}$");
	/** "/2020/12/31/..." or "/2020/12/..." in a URL path: the page's publication month. */
	private static final Pattern DATED_PATH = Pattern.compile("/((?:19|20)\\d{2})/(\\d{1,2})/");
	private static final Set<String> TWO_LEVEL_SUFFIXES = Set.of("co", "com", "org", "net", "ac", "gov", "edu");
	private static final List<String> REGISTRY_PATHS = List.of("pypi.org/project/", "npmjs.com/package/", "crates.io/crates/", "rubygems.org/gems/", "nuget.org/packages/", "pkg.go.dev/",
			"central.sonatype.com/artifact/", "mvnrepository.com/artifact/", "repo.maven.apache.org/maven2/", "repo1.maven.org/maven2/", "hub.docker.com/", "packagist.org/packages/",
			"pub.dev/packages/", "formulae.brew.sh/");

	private static volatile List<VersionProfile> profiles;

	private VersionProfiles() {
	}

	// ------------------------------------------------------------- registry

	public static List<VersionProfile> all() {
		List<VersionProfile> loaded = profiles;
		if (loaded == null) {
			synchronized (VersionProfiles.class) {
				if (profiles == null) {
					profiles = load();
				}
				loaded = profiles;
			}
		}
		return loaded;
	}

	public static Optional<VersionProfile> byId(String id) {
		return all().stream().filter(profile -> profile.is(id)).findFirst();
	}

	/** Profile by id; fails fast when the bundled registry lacks it. */
	public static VersionProfile require(String id) {
		return byId(id).orElseThrow(() -> new IllegalStateException("Missing version profile '" + id + "' in " + RESOURCE));
	}

	private static List<VersionProfile> load() {
		try (InputStream input = VersionProfiles.class.getClassLoader().getResourceAsStream(RESOURCE)) {
			if (input == null) {
				throw new IllegalStateException(RESOURCE + " not found on the classpath");
			}
			return parse(new String(input.readAllBytes(), StandardCharsets.UTF_8));
		} catch (IOException exception) {
			throw new IllegalStateException("Cannot read " + RESOURCE, exception);
		}
	}

	@SuppressWarnings("unchecked")
	private static List<VersionProfile.Statement> statements(Object value) {
		List<VersionProfile.Statement> result = new ArrayList<>();
		for (Object entry : (List<Object>) Objects.requireNonNullElse(value, List.of())) {
			Map<String, Object> map = (Map<String, Object>) entry;
			result.add(new VersionProfile.Statement(Pattern.compile((String) map.get("pattern"), Pattern.CASE_INSENSITIVE | Pattern.DOTALL),
					Objects.requireNonNullElse((String) map.get("label"), "stated on the official page")));
		}
		return result;
	}

	@SuppressWarnings("unchecked")
	private static List<VersionProfile.ResultScore> resultScores(Object value) {
		List<VersionProfile.ResultScore> result = new ArrayList<>();
		for (Object entry : (List<Object>) Objects.requireNonNullElse(value, List.of())) {
			Map<String, Object> map = (Map<String, Object>) entry;
			String title = (String) map.get("title");
			result.add(new VersionProfile.ResultScore((String) map.get("url"), (String) map.get("text"), title == null ? null : Pattern.compile(title, Pattern.CASE_INSENSITIVE),
					((Number) map.get("weight")).doubleValue()));
		}
		return result;
	}

	/** Parses a registry document; public for tests and custom registries. */
	@SuppressWarnings("unchecked")
	public static List<VersionProfile> parse(String json) {
		Map<String, Object> root = JsonParser.parseObject(json);
		List<VersionProfile> result = new ArrayList<>();
		for (Object entry : (List<Object>) root.getOrDefault("profiles", List.of())) {
			Map<String, Object> map = (Map<String, Object>) entry;
			String id = (String) map.get("id");
			try {
				result.add(new VersionProfile(id, (String) map.get("name"), Pattern.compile((String) map.get("subject"), Pattern.CASE_INSENSITIVE),
						new LinkedHashSet<>(strings(map.get("extraSubjectWords"))), map.get("answerVersion") == null ? null : Pattern.compile((String) map.get("answerVersion"), Pattern.CASE_INSENSITIVE),
						(String) map.get("evidenceProduct"), strings(map.get("versionSources")), strings(map.get("docsHosts")), strings(map.get("releaseUrlHints")),
						strings(map.get("rejectUrlHints")), strings(map.get("scopedUrls")).stream().map(Pattern::compile).toList(), (String) map.get("wikipediaArticle"),
						map.get("releaseCadenceMonths") == null ? null : ((Number) map.get("releaseCadenceMonths")).intValue(),
						map.get("officialQuery") instanceof String single ? List.of(single) : strings(map.get("officialQuery")), statements(map.get("statements")),
						map.get("ltsStatement") == null ? null : Pattern.compile((String) map.get("ltsStatement"), Pattern.CASE_INSENSITIVE | Pattern.DOTALL), (String) map.get("answerName"),
						strings(map.get("discoveryQueries")), resultScores(map.get("resultScores")),
						resultScores(map.get("fetchScores")), map.get("scopedFetchWeight") == null ? 0 : ((Number) map.get("scopedFetchWeight")).intValue()));
			} catch (RuntimeException exception) {
				throw new IllegalStateException("Invalid version profile '" + id + "' in " + RESOURCE + ": " + exception.getMessage(), exception);
			}
		}
		return List.copyOf(result);
	}

	@SuppressWarnings("unchecked")
	private static List<String> strings(Object value) {
		if (value == null) {
			return List.of();
		}
		return ((List<Object>) value).stream().map(String::valueOf).toList();
	}

	// ---------------------------------------------------- subject detection

	/** Lower-cases and canonicalises spellings ("springboot", "nodejs"). */
	public static String normalizeQuestion(String text) {
		String lower = Objects.requireNonNullElse(text, "").toLowerCase(Locale.ROOT);
		lower = lower.replaceAll("\\bspringboot\\b", "spring boot").replaceAll("\\bnode\\s*js\\b", "node.js");
		lower = lower.replaceAll("[^\\p{L}\\p{N}.+#'\\-\\s]", " ").replaceAll("(?<![\\p{N}\\p{L}])\\.|\\.(?![\\p{N}\\p{L}])", " ");
		return lower.replaceAll("\\s+", " ").trim();
	}

	/**
	 * The product the question asks about. Returns {@link VersionSubject#NONE}
	 * when no subject phrase can be found.
	 */
	public static VersionSubject detect(String question) {
		String normalized = normalizeQuestion(question);
		String span = subjectSpan(normalized);
		if (span.isBlank()) {
			return VersionSubject.NONE;
		}
		VersionProfile best = null;
		int bestStart = Integer.MAX_VALUE;
		int bestLength = -1;
		for (VersionProfile profile : all()) {
			Matcher matcher = profile.subjectPattern().matcher(span);
			if (!matcher.find() || !coversSpan(profile, span)) {
				continue;
			}
			int length = matcher.end() - matcher.start();
			if (matcher.start() < bestStart || (matcher.start() == bestStart && length > bestLength)) {
				best = profile;
				bestStart = matcher.start();
				bestLength = length;
			}
		}
		if (best != null) {
			return new VersionSubject(best, span);
		}
		VersionProfile misspelled = misspelledProfile(span);
		if (misspelled != null) {
			return new VersionSubject(misspelled, span);
		}
		String product = Arrays.stream(span.split(" ")).filter(token -> !NUMERIC_TOKEN.matcher(token).matches()).reduce((left, right) -> left + " " + right).orElse(span);
		return new VersionSubject(null, product);
	}

	/**
	 * The product mentioned in any kind of question (not only version questions),
	 * for choosing official documentation hosts. Prefers the earliest mention that
	 * is not inside a "for/with/in X" context phrase.
	 */
	public static Optional<VersionProfile> mentioned(String text) {
		VersionSubject subject = detect(text);
		if (subject.isKnown()) {
			return Optional.of(subject.profile());
		}
		if (!subject.productName().isBlank()) {
			/*
			 * An unregistered subject: use a profile only when the subject itself starts
			 * with it ("ollama tool calling documentation", "docker desktop"), never for
			 * a product named elsewhere ("pandas ... python" is not about Python).
			 */
			String product = subject.productName();
			for (VersionProfile profile : all()) {
				Matcher matcher = profile.subjectPattern().matcher(product);
				if (matcher.find() && matcher.start() == 0) {
					return Optional.of(profile);
				}
			}
			return Optional.empty();
		}
		String normalized = normalizeQuestion(text);
		VersionProfile best = null;
		int bestStart = Integer.MAX_VALUE;
		VersionProfile fallback = null;
		int fallbackStart = Integer.MAX_VALUE;
		for (VersionProfile profile : all()) {
			Matcher matcher = profile.subjectPattern().matcher(normalized);
			while (matcher.find()) {
				String before = normalized.substring(0, matcher.start()).trim();
				boolean context = before.matches("(?s).*\\b(?:for|with|in|on|using|under|via)$");
				if (!context && matcher.start() < bestStart) {
					best = profile;
					bestStart = matcher.start();
				}
				if (matcher.start() < fallbackStart) {
					fallback = profile;
					fallbackStart = matcher.start();
				}
			}
		}
		return Optional.ofNullable(best != null ? best : fallback);
	}

	static String subjectSpan(String normalized) {
		List<String> candidates = new ArrayList<>();
		Matcher of = OF_SUBJECT.matcher(normalized);
		if (of.find()) {
			candidates.add(of.group(1));
		}
		Matcher intent = INTENT.matcher(normalized);
		List<int[]> hits = new ArrayList<>();
		while (intent.find()) {
			hits.add(new int[] { intent.start(), intent.end() });
		}
		if (hits.isEmpty()) {
			candidates.add(normalized);
		} else {
			candidates.add(normalized.substring(0, hits.getFirst()[0]));
			for (int i = 0; i + 1 < hits.size(); i++) {
				candidates.add(normalized.substring(hits.get(i)[1], hits.get(i + 1)[0]));
			}
			candidates.add(normalized.substring(hits.getLast()[1]));
		}
		for (String candidate : candidates) {
			String cleaned = cleanSpan(candidate);
			if (!cleaned.isBlank()) {
				return cleaned;
			}
		}
		return "";
	}

	/*
	 * A leading "as per" / "according to" introduces the source, not the product. (D-58)
	 */
	private static final Pattern SOURCE_PHRASE = Pattern.compile("^(?:(?:as\\s+)?per|according\\s+to|based\\s+on|going\\s+by)\\s+(?:the\\s+)?");

	private static String cleanSpan(String raw) {
		String text = SOURCE_PHRASE.matcher(Objects.requireNonNullElse(raw, "").trim()).replaceFirst("");
		/* Leading prepositions are part of a filler phrase ("in python, ..."). */
		Matcher cut = PREPOSITION.matcher(text);
		while (cut.find()) {
			if (cut.start() == 0) {
				continue;
			}
			text = text.substring(0, cut.start());
			break;
		}
		List<String> kept = new ArrayList<>();
		for (String token : text.split(" ")) {
			String clean = token.replaceAll("^[-']+|[-']+$", "");
			if (!clean.isBlank() && !FILLER.contains(clean) && !PREPOSITION.matcher(clean).matches()) {
				kept.add(clean);
			}
		}
		return String.join(" ", kept);
	}

	/*
	 * The subject, letters only, may differ from a profile's name by one letter (two for names
	 * of nine or more letters): a wrong, missing, extra or swapped letter. Names under five
	 * letters (Go, Rust, Java) are not matched this way, and the first letter must agree, so
	 * "locker" is not Docker. (D-59)
	 */
	static VersionProfile misspelledProfile(String span) {
		String subject = Arrays.stream(Objects.requireNonNullElse(span, "").split(" ")).filter(token -> !NUMERIC_TOKEN.matcher(token).matches() && !FILLER.contains(token))
				.reduce("", String::concat).replaceAll("[^\\p{L}\\p{N}]+", "");
		if (subject.length() < 5) {
			return null;
		}
		VersionProfile best = null;
		int bestDistance = Integer.MAX_VALUE;
		boolean tie = false;
		for (VersionProfile profile : all()) {
			String name = profile.displayName().toLowerCase(Locale.ROOT).replaceAll("\\(.*?\\)", "").replaceAll("[^\\p{L}\\p{N}]+", "");
			if (name.length() < 5 || name.charAt(0) != subject.charAt(0)) {
				continue;
			}
			int allowed = name.length() >= 9 ? 2 : 1;
			int distance = editDistance(subject, name);
			if (distance > allowed) {
				continue;
			}
			if (distance < bestDistance) {
				best = profile;
				bestDistance = distance;
				tie = false;
			} else if (distance == bestDistance) {
				tie = true;
			}
		}
		return tie ? null : best;
	}

	/** Optimal string alignment distance: insertions, deletions, substitutions and adjacent swaps. */
	static int editDistance(String a, String b) {
		int[][] d = new int[a.length() + 1][b.length() + 1];
		for (int i = 0; i <= a.length(); i++) {
			d[i][0] = i;
		}
		for (int j = 0; j <= b.length(); j++) {
			d[0][j] = j;
		}
		for (int i = 1; i <= a.length(); i++) {
			for (int j = 1; j <= b.length(); j++) {
				int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
				d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost);
				if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
					d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
				}
			}
		}
		return d[a.length()][b.length()];
	}

	private static boolean coversSpan(VersionProfile profile, String span) {
		boolean[] covered = new boolean[span.length()];
		Matcher matcher = profile.subjectPattern().matcher(span);
		while (matcher.find()) {
			for (int i = matcher.start(); i < matcher.end(); i++) {
				covered[i] = true;
			}
		}
		int index = 0;
		for (String token : span.split(" ")) {
			int start = span.indexOf(token, index);
			index = start + token.length();
			boolean tokenCovered = true;
			for (int i = start; i < index; i++) {
				tokenCovered &= covered[i];
			}
			if (tokenCovered || NUMERIC_TOKEN.matcher(token).matches() || profile.extraSubjectWords().contains(token) || FILLER.contains(token)) {
				continue;
			}
			return false;
		}
		return true;
	}

	// --------------------------------------------------------- generic rules

	/**
	 * True when the URL path pins one release line: a pure version segment
	 * (".../24/", ".../3.12/", ".../v2.1.0") or a release-notes file named after
	 * a version (".../24all-relnotes.html", ".../24-0-2-relnotes.html"). Date
	 * segments of blog URLs (/2026/10/01/) are not versions.
	 */
	public static boolean isVersionScopedUrl(String url) {
		return isVersionScopedUrl(url, java.time.LocalDate.now());
	}

	/**
	 * As {@link #isVersionScopedUrl(String)}, with a dated page more than twelve months older
	 * than {@code today} also counted: an announcement from /2020/12/31/ says which release was
	 * new then, not now. (D-60)
	 */
	public static boolean isVersionScopedUrl(String url, java.time.LocalDate today) {
		VersionProfile.ParsedUrl parsed = VersionProfile.ParsedUrl.of(url);
		if (parsed == null) {
			return false;
		}
		Matcher dated = DATED_PATH.matcher(parsed.path());
		if (dated.find()) {
			int year = Integer.parseInt(dated.group(1));
			int month = dated.group(2) == null ? 12 : Integer.parseInt(dated.group(2));
			if (month >= 1 && month <= 12 && java.time.YearMonth.of(year, month).plusMonths(12).isBefore(java.time.YearMonth.from(today))) {
				return true;
			}
		}
		boolean afterYear = false;
		for (String rawSegment : parsed.path().split("/")) {
			String segment = rawSegment.replaceFirst("\\.html?$", "");
			if (segment.isEmpty()) {
				continue;
			}
			if (YEAR_SEGMENT.matcher(segment).matches()) {
				afterYear = true;
				continue;
			}
			if (afterYear && segment.matches("\\d{1,2}")) {
				continue;
			}
			afterYear = false;
			if (PURE_VERSION_SEGMENT.matcher(segment).matches() || RELNOTES_SEGMENT.matcher(segment).matches()) {
				return true;
			}
		}
		return false;
	}

	/**
	 * A page for one release series of the product, named product-number:
	 * gcc.gnu.org/gcc-16/ ("GCC 16 Release Series"). It lists 16.1 and 16.2, but
	 * cannot show that no GCC 17 exists, so it never proves the latest version.
	 * A blog slug right after a date (/2026/11/12/rust-1.100.0/) is an
	 * announcement, not a series page, and is not matched.
	 */
	public static boolean isSeriesPageUrl(String url, VersionSubject subject) {
		VersionProfile.ParsedUrl parsed = VersionProfile.ParsedUrl.of(url);
		if (parsed == null || subject == null) {
			return false;
		}
		/*
		 * Registered products too: gradle.org/whats-new/gradle-9/ covers the Gradle 9 line only, and its sentence "Gradle 9
		 * embeds the latest stable release of the Kotlin 2.2.x runtime" was read as Gradle 2.2. A number that is part of the
		 * product's own name (extraSubjectWords: Windows "11", Python "3") makes the segment the product's page, not a
		 * series page, so "windows-11" stays usable. (D-73)
		 */
		String product;
		Set<String> nameNumbers;
		if (subject.isKnown()) {
			product = subject.profile().id();
			nameNumbers = subject.profile().extraSubjectWords();
		} else {
			product = String.join("-", subject.productTokens());
			nameNumbers = Set.of();
		}
		if (product.isBlank()) {
			return false;
		}
		Pattern series = Pattern.compile("(?i)" + Pattern.quote(product) + "-v?(\\d+)(?:\\.\\d+)?");
		boolean afterDate = false;
		for (String rawSegment : parsed.path().split("/")) {
			String segment = rawSegment.replaceFirst("\\.html?$", "");
			if (segment.isEmpty()) {
				continue;
			}
			if (YEAR_SEGMENT.matcher(segment).matches() || (afterDate && segment.matches("\\d{1,2}"))) {
				afterDate = true;
				continue;
			}
			Matcher seriesSegment = series.matcher(segment);
			if (!afterDate && seriesSegment.matches() && !nameNumbers.contains(seriesSegment.group(1))) {
				return true;
			}
			afterDate = false;
		}
		return false;
	}

	/**
	 * True when a page plausibly comes from the product itself. Registered
	 * products use their version sources; others need the product name in the
	 * host (rust-lang.org, kotlinlang.org, pandas.pydata.org), in the GitHub
	 * repository path, or in a package-registry path.
	 */
	public static boolean isPlausiblyOfficial(String url, VersionSubject subject) {
		if (subject == null) {
			return false;
		}
		if (subject.isKnown()) {
			return subject.profile().isVersionSource(url);
		}
		VersionProfile.ParsedUrl parsed = VersionProfile.ParsedUrl.of(url);
		List<String> tokens = subject.productTokens();
		if (parsed == null || !parsed.https() || tokens.isEmpty()) {
			return false;
		}
		String compact = String.join("", tokens);
		if (parsed.hostIs("github.com")) {
			String[] parts = parsed.path().split("/");
			String owner = parts.length > 1 ? parts[1] : "";
			String repo = parts.length > 2 ? parts[2] : "";
			/*
			 * The repository is often named after the distinctive word only
			 * (microsoft/terminal for "Windows Terminal").
			 */
			boolean repoIsProductWord = tokens.stream().anyMatch(token -> token.length() >= 4 && repo.equals(token));
			return nameMatches(repo, tokens, compact) || nameMatches(owner, tokens, compact) || repoIsProductWord;
		}
		String hostAndPath = parsed.host() + parsed.path();
		for (String registry : REGISTRY_PATHS) {
			if (hostAndPath.startsWith(registry) || hostAndPath.contains("." + registry)) {
				String rest = hostAndPath.substring(hostAndPath.indexOf(registry) + registry.length());
				return Arrays.stream(rest.split("/")).anyMatch(segment -> nameMatches(segment, tokens, compact));
			}
		}
		String[] labels = parsed.host().split("\\.");
		for (int i = 0; i < labels.length - 1; i++) {
			if (nameMatches(labels[i], tokens, compact)) {
				return true;
			}
		}
		return false;
	}

	private static boolean nameMatches(String label, List<String> tokens, String compact) {
		String value = Objects.requireNonNullElse(label, "").toLowerCase(Locale.ROOT);
		if (value.isEmpty()) {
			return false;
		}
		if (value.equals(compact) || value.replace("-", "").equals(compact)) {
			return true;
		}
		if (compact.length() >= 3 && value.replace("-", "").contains(compact)) {
			return true;
		}
		/* A single distinctive token of 4+ letters ("kotlin" in "kotlinlang"). */
		return tokens.size() == 1 && tokens.getFirst().length() >= 4 && value.contains(tokens.getFirst());
	}

	/** example.co.uk -> example.co.uk, docs.rust-lang.org -> rust-lang.org. */
	public static String registrableDomain(String url) {
		VersionProfile.ParsedUrl parsed = VersionProfile.ParsedUrl.of(url);
		if (parsed == null) {
			return "";
		}
		String[] labels = parsed.host().split("\\.");
		if (labels.length <= 2) {
			return parsed.host();
		}
		int take = labels[labels.length - 1].length() == 2 && TWO_LEVEL_SUFFIXES.contains(labels[labels.length - 2]) ? 3 : 2;
		return String.join(".", Arrays.copyOfRange(labels, labels.length - take, labels.length));
	}
}
