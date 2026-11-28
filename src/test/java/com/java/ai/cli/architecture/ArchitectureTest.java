package com.java.ai.cli.architecture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * The layering rules, checked against the source: dependencies point inward,
 * from the entry points to the agent to the infrastructure, never back.
 *
 * <pre>
 * entry points  (root: AiAgent, eval)
 *      v
 * agent         orchestration; agent.question / query / evidence / answer / log
 *      v
 * infrastructure  search, web, tool, version, source, provider, routing
 *      v
 * core          model (messages, tool protocol), config, security, json, exception
 * </pre>
 */
class ArchitectureTest {

	private static final String ROOT = "com.java.ai.cli";
	private static final Pattern REFERENCE = Pattern.compile("\\bcom\\.java\\.ai\\.cli\\.((?:[a-z]\\w*\\.)*[a-z]\\w*)\\.[A-Z]");
	private static final Pattern COMMENT_OR_STRING = Pattern.compile("/\\*.*?\\*/|//[^\\n]*|\"(?:\\\\.|[^\"\\\\])*\"", Pattern.DOTALL);

	/**
	 * A parent package that holds an interface and the factory for its adapters
	 * (SearchManager builds the search engines, DefaultToolRegistry the tools)
	 * forms a cycle with the adapters' subpackage. These two are accepted; any
	 * other cycle fails.
	 */
	private static final Set<Set<String>> ACCEPTED_CYCLES = Set.of(Set.of("search", "search.engine"), Set.of("tool", "tool.crawler", "tool.search"));

	private static Path sourceRoot() {
		Path fromWorkingDirectory = Path.of("src/main/java");
		if (Files.isDirectory(fromWorkingDirectory)) {
			return fromWorkingDirectory;
		}
		try {
			// Next to src/main/resources, when the tests run from another directory.
			Path resources = Path.of(ArchitectureTest.class.getClassLoader().getResource("version-profiles.json").toURI()).getParent();
			return resources.resolveSibling("java");
		} catch (URISyntaxException exception) {
			throw new IllegalStateException(exception);
		}
	}

	/** package (relative to com.java.ai.cli, "" for the root) to the packages it references. */
	private static Map<String, Set<String>> dependencies() {
		Path base = sourceRoot().resolve(ROOT.replace('.', '/'));
		Map<String, Set<String>> dependencies = new TreeMap<>();
		try (Stream<Path> files = Files.walk(base)) {
			for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
				String from = base.relativize(file.getParent()).toString().replace(java.io.File.separatorChar, '.');
				String code = COMMENT_OR_STRING.matcher(Files.readString(file, StandardCharsets.UTF_8)).replaceAll(" ");
				Matcher reference = REFERENCE.matcher(code);
				Set<String> targets = dependencies.computeIfAbsent(from, ignored -> new TreeSet<>());
				while (reference.find()) {
					if (!reference.group(1).equals(from)) {
						targets.add(reference.group(1));
					}
				}
			}
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
		return dependencies;
	}

	private static boolean within(String pkg, String layer) {
		return pkg.equals(layer) || pkg.startsWith(layer + ".");
	}

	@Test
	void onlyTheEntryPointsDependOnTheAgent() {
		List<String> violations = new ArrayList<>();
		dependencies().forEach((from, targets) -> {
			boolean allowed = from.isEmpty() || within(from, "eval") || within(from, "agent");
			for (String target : targets) {
				if (within(target, "agent") && !allowed) {
					violations.add(from + " -> " + target);
				}
			}
		});
		assertEquals(List.of(), violations, "infrastructure must not depend on the agent");
	}

	@Test
	void theAgentsInnerPackagesDoNotDependOnTheOrchestration() {
		List<String> violations = new ArrayList<>();
		dependencies().forEach((from, targets) -> {
			if (within(from, "agent") && !from.equals("agent") && targets.contains("agent")) {
				violations.add(from + " -> agent");
			}
		});
		assertEquals(List.of(), violations, "agent.question/query/evidence/answer/log are used by the loop, not the reverse");
	}

	@Test
	void theCoreDependsOnNothingAbove() {
		Map<String, Set<String>> dependencies = dependencies();
		Set<String> core = Set.of("model", "json", "exception", "security", "source");
		List<String> violations = new ArrayList<>();
		for (String pkg : core) {
			for (String target : dependencies.getOrDefault(pkg, Set.of())) {
				if (!core.contains(target)) {
					violations.add(pkg + " -> " + target);
				}
			}
		}
		assertEquals(List.of(), violations, "model, json, exception, security and source are the core");
	}

	@Test
	void noPackageCyclesBeyondTheAcceptedFactories() {
		Map<String, Set<String>> dependencies = dependencies();
		List<Set<String>> cycles = stronglyConnected(dependencies).stream().filter(component -> component.size() > 1).toList();
		List<Set<String>> unexpected = cycles.stream().filter(component -> !ACCEPTED_CYCLES.contains(component)).toList();
		assertTrue(unexpected.isEmpty(), "package cycles: " + unexpected);
	}

	/** Tarjan's algorithm, iterative. */
	private static List<Set<String>> stronglyConnected(Map<String, Set<String>> graph) {
		Set<String> nodes = new TreeSet<>(graph.keySet());
		graph.values().forEach(nodes::addAll);
		Map<String, Integer> index = new HashMap<>();
		Map<String, Integer> low = new HashMap<>();
		Deque<String> stack = new ArrayDeque<>();
		Set<String> onStack = new HashSet<>();
		List<Set<String>> components = new ArrayList<>();
		int[] counter = { 0 };
		for (String start : nodes) {
			if (index.containsKey(start)) {
				continue;
			}
			Deque<Object[]> work = new ArrayDeque<>();
			work.push(new Object[] { start, new ArrayList<>(graph.getOrDefault(start, Set.of())).iterator() });
			index.put(start, counter[0]);
			low.put(start, counter[0]++);
			stack.push(start);
			onStack.add(start);
			while (!work.isEmpty()) {
				Object[] frame = work.peek();
				String node = (String) frame[0];
				@SuppressWarnings("unchecked")
				java.util.Iterator<String> next = (java.util.Iterator<String>) frame[1];
				if (next.hasNext()) {
					String target = next.next();
					if (!index.containsKey(target)) {
						index.put(target, counter[0]);
						low.put(target, counter[0]++);
						stack.push(target);
						onStack.add(target);
						work.push(new Object[] { target, new ArrayList<>(graph.getOrDefault(target, Set.of())).iterator() });
					} else if (onStack.contains(target)) {
						low.put(node, Math.min(low.get(node), index.get(target)));
					}
					continue;
				}
				work.pop();
				if (!work.isEmpty()) {
					String parent = (String) work.peek()[0];
					low.put(parent, Math.min(low.get(parent), low.get(node)));
				}
				if (low.get(node).equals(index.get(node))) {
					Set<String> component = new HashSet<>();
					String member;
					do {
						member = stack.pop();
						onStack.remove(member);
						component.add(member);
					} while (!member.equals(node));
					components.add(component);
				}
			}
		}
		return components;
	}
}
