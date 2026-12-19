package jp.co.comona.s3download;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Properties;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jline.keymap.KeyMap;
import org.jline.reader.Binding;
import org.jline.reader.History.Entry;
import org.jline.reader.LineReader;
import org.jline.reader.LineReaderBuilder;
import org.jline.reader.Reference;
import org.jline.reader.impl.history.DefaultHistory;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CommonPrefix;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Object;

/**
 * S3 downloader.
 * @author kageyama
 * @date: 2026/07/26
 */
public class Downloader {

	private static final String EXIT = "exit";
	private static final String HELP = "help";
	private static final String SHORT_HELP = "?";
	private static final String PWD = "pwd";
	private static final String LS = "ls";
	private static final String LSR = "lsr";
	private static final String CD = "cd";	// has 1 argument.
	private static final String DL = "dl";	// has 1 argument.
	private static final char ASTERISK = '*';
	private static final String DIR_SEPARATOR = "/";
	private static final String COMPLETE_INPUT = "complete-s3-input";
	private static final String[] COMMANDS = {CD, DL, EXIT, HELP, LS, LSR, PWD, SHORT_HELP};
	private static final Pattern INPUT_PARTS = Pattern.compile("^(\\s*)(\\S*)(\\s*)(.*)$");

	private final Properties properties;
	private final String download;
	private S3Client s3 = null;
	private String bucket = null;
	private File downloadDir = null;
	private String currentPrefix = "";

	/**
	 * constructor.
	 * @param properties connection settings.
	 * @param download download s3 file path.
	 */
	Downloader(Properties properties, String download) {
		this.properties = properties;
		this.download = download;
	}

	/**
	 * execute.
	 * @return 0 if success, non 0 if error.
	 * @throws IOException 
	 * @throws IllegalArgumentException
	 */
	private int exec() throws IOException, IllegalArgumentException {
		String accessKeyId = properties.getProperty("accessKeyId");
		if ((accessKeyId == null) || accessKeyId.isEmpty()) {
			throw new IllegalArgumentException("Missing required property 'accessKeyId'. Please check your properties file.");
		}
		String secretAccessKey = properties.getProperty("secretAccessKey");
		if ((secretAccessKey == null) || secretAccessKey.isEmpty()) {
			throw new IllegalArgumentException("Missing required property 'secretAccessKey'. Please check your properties file.");
		}
		AwsBasicCredentials credentials = AwsBasicCredentials.create(accessKeyId, secretAccessKey);

		bucket = properties.getProperty("bucket");
		if ((bucket == null) || bucket.isEmpty()) {
			throw new IllegalArgumentException("Missing required property 'bucket'. Please check your properties file.");
		}
		String regionName = properties.getProperty("region");
		if ((regionName == null) || regionName.isEmpty()) {
			throw new IllegalArgumentException("Missing required property 'region'. Please check your properties file.");
		}
		Region region = Region.of(regionName);

		downloadDir = new File(System.getProperty("user.home"), "Downloads");

		try (S3Client s3 = S3Client.builder()
					.region(region)
					.credentialsProvider(StaticCredentialsProvider.create(credentials))
					.build();
				Terminal terminal = TerminalBuilder.builder().system(true).build();) {

			LineReader reader = LineReaderBuilder.builder().terminal(terminal).build();

			this.s3 = s3;

			if ((download != null) && !download.isEmpty()) {	// download command line argument & exit process.
				String command = String.format("%s \"%s\"", DL, download);
				try {
					download(command, reader);
					System.out.println("file: " + download + " downloaded.");
					return 0;	// argument file download success.
				} catch (NoSuchKeyException e) {
					System.out.println(e.getLocalizedMessage());
					return -1;	// argument file download error.
				}
			}

			while (true) {
				String line = readCommand(reader);
				if (!EXIT.equals(line.trim())) {
					execUserInput(line, reader);
				} else {
					System.out.println("Bye!");
					break;
				}
			}
		}

		return 0;
	}

	/**
	 * Reads a command with Tab completion enabled for this prompt.
	 * @param reader the line reader used by the interactive session
	 * @return the command line submitted by the user
	 */
	private String readCommand(LineReader reader) {
		String prompt = "input[/" + currentPrefix + "] $ ";
		reader.getWidgets().put(COMPLETE_INPUT, () -> completeInput(reader, prompt));
		KeyMap<Binding> keyMap = reader.getKeyMaps().get(LineReader.MAIN);
		Binding previousTab = keyMap.getBound("\t");
		keyMap.bind(new Reference(COMPLETE_INPUT), "\t");
		try {
			return reader.readLine(prompt);
		} finally {
			reader.getWidgets().remove(COMPLETE_INPUT);
			keyMap.unbind("\t");
			if (previousTab != null) {
				keyMap.bind(previousTab, "\t");
			}
		}
	}

	/**
	 * Completes a single match or extends the input to the shared prefix before listing matches.
	 * @param reader the line reader holding the current input buffer
	 * @param prompt the command prompt shown above the candidate list
	 * @return whether the Tab key was handled
	 */
	boolean completeInput(LineReader reader, String prompt) {
		String input = reader.getBuffer().toString();
		Matcher parts = INPUT_PARTS.matcher(input);
		if (!parts.matches()) {
			return true;
		}

		String command = parts.group(2);
		SortedSet<String> candidates = new TreeSet<>();
		String beforeCandidate;
		String typed = command;
		boolean ignoreCase = false;
		boolean completingCommand = command.isEmpty() || parts.group(3).isEmpty();
		if (completingCommand) {
			beforeCandidate = parts.group(1);
			for (String name : COMMANDS) {
				if (name.startsWith(command)) {
					candidates.add(name);
				}
			}
		} else {
			beforeCandidate = input.substring(0, parts.start(4));
			typed = parts.group(4);
			if (LS.equals(command) || LSR.equals(command)) {
				// Complete the option locally, leaving the next Tab for path lookup.
				if ("-".equals(typed) || "-i".equals(typed)) {
					reader.getBuffer().clear();
					reader.getBuffer().write(beforeCandidate + "-i ");
					return true;
				}
				ListArgument arg = ListArgument.parse(typed);
				if (arg == null) {
					return true;
				}
				ignoreCase = arg.ignoreCase;
				typed = arg.path;
				beforeCandidate = input.substring(0, input.length() - typed.length());
			}
			try {
				candidates = completePath(command, typed, ignoreCase);
			} catch (SdkException e) {
				reader.printAbove("Could not load S3 completion candidates.");
				return true;
			}
		}

		if (candidates.size() == 1) {
			String candidate = candidates.first();
			if (ignoreCase) {
				String path = commonCandidatePrefix(candidates, unquotePath(typed), true);
				candidate = formatPathCandidate(path, openingQuote(candidate));
			}
			reader.getBuffer().clear();
			reader.getBuffer().write(beforeCandidate + candidate
					+ (parts.group(3).isEmpty() ? " " : ""));
			if ((candidate.startsWith("\"") && candidate.endsWith("/\""))
					|| (candidate.startsWith("'") && candidate.endsWith("/'"))) {
				reader.getBuffer().move(-1);
			}
		} else if (candidates.size() > 1) {
			String prefix = commonCandidatePrefix(candidates, unquotePath(typed), ignoreCase);
			if (prefix.length() > unquotePath(typed).length()) {
				String quote = openingQuote(typed);
				if (quote.isEmpty() && prefix.startsWith("-") && (LS.equals(command) || LSR.equals(command))) {
					quote = "\"";
				}
				String completed = formatPathCandidate(prefix, quote);
				reader.getBuffer().clear();
				reader.getBuffer().write(beforeCandidate + completed);
				if (!completed.equals(prefix)) {
					reader.getBuffer().move(-1);
				}
			}
			reader.printAbove((prompt + input).replaceAll("\\p{Cc}", "?")
					+ "\n" + String.join("\n", candidates));
		}
		return true;
	}

	/** Extend only the untyped suffix, preferring a lowercase spelling seen in the candidates. */
	static String commonCandidatePrefix(SortedSet<String> candidates, String typed, boolean ignoreCase) {
		String prefix = unquotePath(candidates.first());
		if (ignoreCase) {
			// Keep the user's spelling even when only one object matches.
			prefix = typed + prefix.substring(typed.length());
		}
		for (String candidate : candidates) {
			String path = unquotePath(candidate);
			int index = ignoreCase ? typed.length() : 0;
			StringBuilder shared = new StringBuilder(prefix.substring(0, index));
			while (index < prefix.length() && index < path.length()) {
				int first = prefix.codePointAt(index);
				int other = path.codePointAt(index);
				int width = Character.charCount(first);
				if (first != other && (!ignoreCase || !prefix.regionMatches(true, index, path, index, width))) {
					break;
				}
				shared.appendCodePoint(Character.isLowerCase(other) ? other : first);
				index += width;
			}
			prefix = shared.toString();
		}
		return prefix;
	}

	/** Look up partial names in every matching directory, preserving the typed path. */
	SortedSet<String> completePath(String command, String argument, boolean ignoreCase) {
		SortedSet<String> candidates = new TreeSet<>();
		boolean listCommand = LS.equals(command) || LSR.equals(command);
		if (!CD.equals(command) && !DL.equals(command) && !listCommand) {
			return candidates;
		}

		String quote = openingQuote(argument);
		String path = unquotePath(argument);
		if (listCommand && (path.indexOf(ASTERISK) >= 0 || path.indexOf('?') >= 0)) {
			return candidates;
		}

		int nameStart = path.lastIndexOf(DIR_SEPARATOR) + 1;
		String directory = path.substring(0, nameStart);
		String name = path.substring(nameStart);
		List<String> parents;
		if (DL.equals(command)) {
			// Download uses the object key literally, including any internal slashes.
			parents = new ArrayList<>();
			parents.add(directory.startsWith(DIR_SEPARATOR) ? directory.substring(1)
					: (currentPrefix.isEmpty() ? "" : currentPrefix + DIR_SEPARATOR) + directory);
		} else {
			parents = resolveDirectories(directory, ignoreCase);
		}

		for (String parent : parents) {
			// A case-sensitive S3 prefix would discard valid variants before completion.
			for (ListObjectsV2Response response : pages(ignoreCase ? parent : parent + name)) {
				for (CommonPrefix prefix : response.commonPrefixes()) {
					String entry = prefix.prefix().substring(parent.length());
					if (entry.regionMatches(ignoreCase, 0, name, 0, name.length())) {
						addPathCandidate(candidates, directory + entry, quote, listCommand);
					}
				}
				if (!CD.equals(command)) {
					for (S3Object object : response.contents()) {
						String entry = object.key().substring(parent.length());
						if (!entry.isEmpty() && !entry.endsWith(DIR_SEPARATOR)
								&& entry.regionMatches(ignoreCase, 0, name, 0, name.length())) {
							addPathCandidate(candidates, directory + entry, quote, listCommand);
						}
					}
				}
			}
		}
		return candidates;
	}

	/**
	 * Adds a path that the command can accept, quoting it when needed for input.
	 * @param candidates the set that collects formatted candidates
	 * @param path the path in the relative or absolute form entered by the user
	 * @param quote the user's opening quote, or an empty string for unquoted input
	 * @param listCommand whether the command is ls or lsr and applies wildcard rules
	 */
	private static void addPathCandidate(SortedSet<String> candidates, String path, String quote, boolean listCommand) {
		// Control characters cannot be safely printed or inserted into a single-line prompt.
		if (path.chars().anyMatch(Character::isISOControl)
				|| (listCommand && (path.indexOf(ASTERISK) >= 0 || path.indexOf('?') >= 0))) {
			return;
		}
		// Quote option-like keys so accepting a candidate cannot change the command.
		if (listCommand && path.startsWith("-") && quote.isEmpty()) {
			quote = "\"";
		}
		candidates.add(formatPathCandidate(path, quote));
	}

	/**
	 * Returns the leading quote, or an empty string for unquoted input.
	 * @param argument the input or formatted path candidate
	 * @return the opening quote if present
	 */
	private static String openingQuote(String argument) {
		return argument.startsWith("\"") || argument.startsWith("'") ? argument.substring(0, 1) : "";
	}

	/**
	 * Extracts the path text from quoted or unquoted input, including an unfinished quote.
	 * @param argument the input or formatted path candidate
	 * @return the path without its enclosing quotes
	 */
	private static String unquotePath(String argument) {
		String quote = openingQuote(argument);
		String trimmed = argument.trim();
		if (quote.isEmpty()) {
			return trimmed;
		}
		return trimmed.length() > 1 && trimmed.endsWith(quote)
				? trimmed.substring(1, trimmed.length() - 1) : argument.substring(1);
	}

	/**
	 * Wraps a path in the existing quote style or adds quotes when required.
	 * @param path the unquoted path or shared prefix
	 * @param quote the opening quote to preserve, or an empty string
	 * @return the path formatted for the command line
	 */
	private static String formatPathCandidate(String path, String quote) {
		if (quote.isEmpty() && (!openingQuote(path).isEmpty()
				|| path.chars().anyMatch(Character::isWhitespace))) {
			quote = "\"";
		}
		return quote + path + quote;
	}

	/**
	 * execute user input.
	 * @param line user input line.
	 * @param reader user input line reader.
	 * @throws IOException 
	 */
	void execUserInput(String line, LineReader reader) throws IOException {
		String trimmed = line.trim();
		if (!trimmed.isEmpty()) {	// do user input.
			boolean unknownCommand = false;
			if (HELP.equals(trimmed) || SHORT_HELP.equals(trimmed)) {
				printHelp();
			} else if (PWD.equals(trimmed)) {
				System.out.println(DIR_SEPARATOR + currentPrefix);
			} else {
				String[] splits = trimmed.split("\\s+");
				if (LS.equals(splits[0]) || LSR.equals(splits[0])) {
					unknownCommand = !listDirectory(trimmed, LSR.equals(splits[0]));
				} else if (splits.length > 1) {
					if (CD.equals(splits[0])) {
						changeDirectory(trimmed);
					} else if (DL.equals(splits[0])) {
						try {
							download(trimmed, reader);
						} catch (NoSuchKeyException e) {
							//e.printStackTrace(System.err);
							String fileName = trimmed.substring(DL.length()).trim();
							System.out.println("file: " + fileName + " not found.");
						}
					} else {
						unknownCommand = true;
					}
				} else {
					unknownCommand = true;
				}
			}

			if (unknownCommand) {
				removeLastUserInputFromHistory(reader);
				System.out.println("Unknown command.");
			}
		}
	}

	/** List a target, resolving every case variant of its parent path first. */
	boolean listDirectory(String userInput, boolean recursive) {
		String[] parts = userInput.split("\\s+", 2);
		String input = parts.length == 2 ? parts[1] : "";
		ListArgument arg = ListArgument.parse(input);
		if (arg == null || (!openingQuote(arg.path).isEmpty()
				&& (arg.path.length() == 1 || !arg.path.endsWith(openingQuote(arg.path))))) {
			return false;
		}
		String path = removeQuote(arg.path);
		if ((path.isEmpty() && !arg.path.isEmpty()) || path.indexOf('?') >= 0) {
			return false;
		}

		boolean directory = path.endsWith(DIR_SEPARATOR);
		String target = path.replaceFirst("/+$", "");
		int start = target.lastIndexOf(DIR_SEPARATOR) + 1;
		String name = target.substring(start);
		if (target.indexOf(ASTERISK) != target.lastIndexOf(ASTERISK)
				|| target.substring(0, start).indexOf(ASTERISK) >= 0
				|| resolveTargetPrefix(currentPrefix, path) == null) {
			return false;
		}

		// A trailing slash lists the contents of a directory. A wildcard with
		// a trailing slash instead filters directory names at each level.
		boolean contents = name.isEmpty() || name.equals(".") || name.equals("..")
				|| (directory && name.indexOf(ASTERISK) < 0);
		NameMatcher filter = contents ? null : new NameMatcher(name, arg.ignoreCase, directory);
		String parent = contents ? path : target.substring(0, start);
		List<String> parents = resolveDirectories(parent, arg.ignoreCase);
		for (String prefix : parents) {
			// Distinguish identical leaf names reached through different case variants.
			DirectoryList output = new DirectoryList(null, parents.size() > 1 ? "/" + prefix : "");
			list(prefix, recursive, filter, output);
		}
		return true;
	}

	/** Resolve only the user-supplied components, keeping the current directory literal. */
	private List<String> resolveDirectories(String path, boolean ignoreCase) {
		List<String> parents = new ArrayList<>();
		ResolvedPath resolved = resolvePath(currentPrefix, path);
		if (resolved == null) {
			return parents;
		}
		if (!ignoreCase) {
			parents.add(resolved.prefix());
			return parents;
		}

		// Only user-supplied components may expand into multiple S3 prefixes.
		parents.add(resolved.base);
		for (String part : resolved.components) {
			List<String> next = new ArrayList<>();
			for (String parent : parents) {
				for (ListObjectsV2Response page : pages(parent)) {
					for (CommonPrefix child : page.commonPrefixes()) {
						String prefix = child.prefix();
						if (prefix.substring(parent.length()).equalsIgnoreCase(part + DIR_SEPARATOR)) {
							next.add(prefix);
						}
					}
				}
			}
			parents = next;
		}
		return parents;
	}

	/** Fetch one level at a time, including all pages of large directories. */
	Iterable<ListObjectsV2Response> pages(String prefix) {
		return s3.listObjectsV2Paginator(ListObjectsV2Request.builder()
				.bucket(bucket).prefix(prefix).delimiter(DIR_SEPARATOR).build());
	}

	/** Traverse independently of display filtering so unmatched parents cannot hide matches. */
	private void list(String parent, boolean recursive, NameMatcher filter, DirectoryList output) {
		boolean wildcard = filter != null && filter.isWildcard();
		// S3 prefix filtering is case-sensitive. Only narrow literal, case-sensitive requests.
		String prefix = filter != null && !wildcard && !filter.ignoreCase ? parent + filter.pattern : parent;
		for (ListObjectsV2Response page : pages(prefix)) {
			for (CommonPrefix child : page.commonPrefixes()) {
				String entry = child.prefix().substring(parent.length());
				boolean match = filter == null || filter.matches(entry.substring(0, entry.length() - 1));
				DirectoryList branch = new DirectoryList(output, entry);
				if (match) {
					branch.show();
				}
				// Reapply the wildcard at every depth, even under a matching directory.
				boolean exactDirectory = filter != null && !wildcard && match;
				if (exactDirectory || (recursive && (wildcard || match))) {
					list(child.prefix(), recursive, wildcard ? filter : null, branch);
				}
			}
			for (S3Object object : page.contents()) {
				if (object.key().equals(parent)) {
					continue;
				}
				String name = object.key().substring(parent.length());
				if (filter == null || (!filter.directoryOnly && filter.matches(name))) {
					output.addFile(name, object);
				}
			}
		}
		output.printFiles();
	}

	/**
	 * change directory.
	 * @param userInput user input.
	 */
	private void changeDirectory(String userInput) {
		String targetPrefix = userInput.substring(CD.length());
		targetPrefix = removeQuote(targetPrefix.trim());
		String nextPrefix = resolveTargetPrefix(currentPrefix, targetPrefix);
		if ((nextPrefix != null) && isDirectoryExist(nextPrefix)) {
			currentPrefix = nextPrefix;
		} else {
			System.out.println("No such directory.");
		}
	}

	/**
	 * check directory exist.
	 * @param userInput user input prefix.
	 * @return true if exist.
	 */
	private boolean isDirectoryExist(String nextPrefix) {
		if (!nextPrefix.endsWith(DIR_SEPARATOR) && !nextPrefix.isEmpty()) {
			nextPrefix += DIR_SEPARATOR;
		}
		ListObjectsV2Request request = ListObjectsV2Request.builder()
				.bucket(bucket)
				.prefix(nextPrefix)
				.delimiter(DIR_SEPARATOR)
				.maxKeys(1)
				.build();
		ListObjectsV2Response response = s3.listObjectsV2(request);
		return !response.contents().isEmpty() || !response.commonPrefixes().isEmpty();
	}

	/**
	 * resolve directory.
	 * @param currentPrefix current prefix.
	 * @param userInput user input.
	 * @return next target prefix. null if user input was wrong.
	 */
	static String resolveTargetPrefix(String currentPrefix, String userInput) {
		ResolvedPath path = resolvePath(currentPrefix, userInput);
		return path == null ? null : path.key();
	}

	/** Separate the literal working directory from the names supplied by the user. */
	private static final class ResolvedPath {
		private String base;
		private final Deque<String> components = new ArrayDeque<>();

		ResolvedPath(String directory) {
			base = directory.isEmpty() ? "" : directory + DIR_SEPARATOR;
		}

		String prefix() {
			return components.isEmpty() ? base : base + String.join(DIR_SEPARATOR, components) + DIR_SEPARATOR;
		}

		String key() {
			String prefix = prefix();
			return prefix.isEmpty() ? "" : prefix.substring(0, prefix.length() - 1);
		}
	}

	/** Normalize before looking up any components, including paths containing "..". */
	private static ResolvedPath resolvePath(String currentPrefix, String input) {
		ResolvedPath path = new ResolvedPath(input.startsWith(DIR_SEPARATOR) ? "" : currentPrefix);
		for (String part : input.split(DIR_SEPARATOR)) {
			if (part.isEmpty() || ".".equals(part)) {
				continue;
			}
			if ("..".equals(part)) {
				if (!path.components.isEmpty()) {
					path.components.removeLast();
				} else if (!path.base.isEmpty()) {
					int slash = path.base.lastIndexOf(DIR_SEPARATOR, path.base.length() - 2);
					path.base = path.base.substring(0, slash + 1);
				} else {
					return null;
				}
			} else if (part.matches("\\.{3,}")) {
				return null;
			} else {
				path.components.addLast(part);
			}
		}
		return path;
	}

	/**
	 * download.
	 * @param userInput user input string.
	 * @param reader user input line reader.
	 * @throws IOException
	 * @throws NoSuchKeyException
	 */
	private void download(String userInput, LineReader reader) throws IOException, NoSuchKeyException {
		String filePath = userInput.substring(DL.length());
		filePath = removeQuote(filePath.trim());

		if (filePath.endsWith(DIR_SEPARATOR)) {
			System.out.println("You cannot download directory.");
			return;
		}

		String downloadFilePath = null;
		if (filePath.startsWith(DIR_SEPARATOR)) {
			downloadFilePath = filePath.substring(1);
		} else {
			if (!currentPrefix.isEmpty()) {
				downloadFilePath = currentPrefix + DIR_SEPARATOR + filePath;
			} else {
				downloadFilePath = filePath;
			}
		}
		String[] fileNames = downloadFilePath.split(DIR_SEPARATOR);

		File renameDownloadFile = null;
		File downloadFile = new File(downloadDir, fileNames[fileNames.length - 1]);
		if (downloadFile.exists()) {

			String fileName = downloadFile.getName();
			int index = fileName.lastIndexOf('.');
			String prefix = "";
			String suffix = "";
			if (index > -1) {
				prefix = fileName.substring(0, index);
				suffix = fileName.substring(index);
			} else {
				prefix = fileName;
			}

			int count = 1;
			while (true) {
				String newFileName = prefix + " (" + count + ")" + suffix;
				renameDownloadFile = new File(downloadDir, newFileName);
				if (!renameDownloadFile.exists()) {
					break;
				}
				count++;
			}

			while (true) {
				String line = reader.readLine(promptForOverwrite(downloadFile, renameDownloadFile));
				removeLastUserInputFromHistory(reader);
				line = line.trim();
				if ("1".equals(line)) {
					renameDownloadFile = null;
					break;
				} else if ("2".equals(line)) {
					break;
				} else if ("3".equals(line)) {
					return;
				}
			}
		}

		Path output = renameDownloadFile == null ? downloadFile.toPath() : renameDownloadFile.toPath();
		GetObjectRequest request = GetObjectRequest.builder().bucket(bucket).key(downloadFilePath).build();
		try (ResponseInputStream<GetObjectResponse> response = s3.getObject(request)) {
			Files.copy(response, output, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	/**
	 * remove last user input from history.
	 * @param reader line reader.
	 * @throws IOException
	 */
	private static void removeLastUserInputFromHistory(LineReader reader) throws IOException {
		DefaultHistory history = (DefaultHistory) reader.getHistory();
		List<String> itemsToKeep = new ArrayList<>();
		for (Entry entry : history) {
			itemsToKeep.add(entry.line());
		}
		history.purge();
		for (int i = 0; i < itemsToKeep.size() - 1; i++) {
			String line = itemsToKeep.get(i);
			history.add(line);
		}
	}

	/**
	 * remove quotation marks.
	 * @param str string.
	 * @return string quotation removed.
	 */
	private static String removeQuote(String str) {
		if ((str.startsWith("\"") && str.endsWith("\"")) ||
				(str.startsWith("\'") && str.endsWith("\'")))	{
			str = str.substring(1, str.length() - 1);
		}
		return str;
	}

	/**
	 * get prompt overwrite message.
	 * @param downloadFile
	 * @param newDownloadFile
	 * @return prompt overwrite message.
	 */
	private static String promptForOverwrite(File downloadFile, File newDownloadFile) {
		StringBuilder sb = new StringBuilder(downloadFile.getAbsolutePath() + " exists\n");
		sb.append("1: overwrite.\n");
		sb.append("2: store in name ").append(newDownloadFile.getName()).append("\n");
		sb.append("3: abort.\n");
		sb.append("choose[1-3] $ ");
		return sb.toString();
	}

	/**
	 * print help.
	 */
	private static void printHelp() {
		System.out.println("help, ?                 show this help.");
		System.out.println("pwd                     show the current directory (prefix).");
		System.out.println("ls                      list the current directory (prefix).");
		System.out.println("ls [-i] target-path     list the specified file or directory.");
		System.out.println("lsr                     list the current directory (prefix) recursively.");
		System.out.println("lsr [-i] target-path    list the specified file or directory recursively.");
		System.out.println("cd directory-path       change the current directory (prefix).");
		System.out.println("dl file-path            download the specified file.");
		System.out.println();
		System.out.println("Options for ls and lsr:");
		System.out.println("  -i                    ignore case when matching names.");
		System.out.println("                        Must be specified before target-path.");
		System.out.println();
		System.out.println("Wildcards for ls and lsr:");
		System.out.println("  *                     match zero or more characters.");
		System.out.println("                        Only one * is allowed in the last path component.");
	}

	/**
	 * load properties.
	 * @param propertiesPath properties file path.
	 * @return properties.
	 * @throws IOException
	 */
	private static Properties prepareProperties(String propertiesPath) throws IOException {
		Properties properties = new Properties();
		File propFile = new File(propertiesPath);
		try (FileInputStream fis = new FileInputStream(propFile)) {
			properties.load(fis);
		}
		return properties;
	}

	/**
	 * entry point.
	 * @param args argument array.
	 */
	public static void main(String[] args) {
		if (CommandLineParser.parseArgument(args, "--help") != null
				|| CommandLineParser.parseArgument(args, "-h") != null
				|| CommandLineParser.parseArgument(args, "-?") != null) {
			doUsage();
			return;
		}

		String propertiesPath = CommandLineParser.parseArgument(args, "-p");
		if ((propertiesPath == null) || propertiesPath.isEmpty()) {
			doUsage();
			System.exit(-1);
		}

		String download = CommandLineParser.parseArgument(args, "-d");

		int result = 0;
		try {
			Downloader downloader = new Downloader(prepareProperties(propertiesPath), download);
			result = downloader.exec();
		} catch (Exception e) {
			e.printStackTrace(System.err);
			result = -1;
		}
		if (result != 0) {
			System.exit(result);
		}
	}

	/**
	 * print usage.
	 */
	private static void doUsage() {
		System.out.println("Downloader -p properties-file-path [-d download-file-path-in-s3]");
		System.out.println("Downloader --help | -h | '-?'");
	}
}
