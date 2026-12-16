package jp.co.comona.s3download;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.TreeSet;

import org.jline.reader.LineReader;
import org.jline.reader.impl.BufferImpl;
import org.junit.jupiter.api.Test;

import software.amazon.awssdk.services.s3.model.CommonPrefix;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Object;

/** Exercise the CLI against local keys, without credentials or an S3 connection. */
class DownloaderTest {
	private final List<String> keys = new ArrayList<>();
	private final List<String> requests = new ArrayList<>();
	private final Downloader downloader = new Downloader(new Properties(), null) {
		@Override
		Iterable<ListObjectsV2Response> pages(String prefix) {
			requests.add(prefix);
			List<ListObjectsV2Response> pages = new ArrayList<>();
			TreeSet<String> directories = new TreeSet<>();
			// Use one entry per page to catch premature termination.
			for (String key : new TreeSet<>(keys)) {
				if (!key.startsWith(prefix)) {
					continue;
				}
				int slash = key.indexOf('/', prefix.length());
				if (slash < 0) {
					S3Object object = S3Object.builder().key(key).size(1L).lastModified(Instant.EPOCH).build();
					pages.add(ListObjectsV2Response.builder().contents(object).build());
				} else {
					directories.add(key.substring(0, slash + 1));
				}
			}
			for (String directory : directories) {
				CommonPrefix child = CommonPrefix.builder().prefix(directory).build();
				pages.add(ListObjectsV2Response.builder().commonPrefixes(child).build());
			}
			return pages;
		}
	};

	private String tab(String input) {
		BufferImpl buffer = new BufferImpl();
		buffer.write(input);
		LineReader reader = (LineReader) Proxy.newProxyInstance(LineReader.class.getClassLoader(),
				new Class<?>[] {LineReader.class}, (proxy, method, args) -> {
					if ("getBuffer".equals(method.getName())) {
						return buffer;
					}
					if ("printAbove".equals(method.getName())) {
						return null;
					}
					throw new AssertionError(method);
				});
		downloader.completeInput(reader, "");
		return buffer.toString();
	}

	private String runCommand(String command) {
		PrintStream original = System.out;
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try {
			System.setOut(new PrintStream(bytes));
			downloader.execUserInput(command, null);
		} catch (IOException e) {
			throw new AssertionError(e);
		} finally {
			System.setOut(original);
		}
		return bytes.toString().replaceAll(" +1 bytes .*", "");
	}

	@Test
	void optionsAreLocalAndMustComeFirst() {
		assertEquals("ls -i ", tab("ls -"));
		assertEquals("lsr -i ", tab("lsr -i"));
		for (String input : Arrays.asList("ls file -i", "ls -i -i file", "ls -I", "ls */x", "ls a**")) {
			assertFalse(downloader.listDirectory(input, false));
		}
		assertTrue(requests.isEmpty());
	}

	@Test
	void quotedOptionsAreNames() {
		keys.addAll(Arrays.asList("-i", "-I", "file -i"));
		assertEquals("-i\n", runCommand("ls \"-i\""));
		assertEquals("-I\n-i\n", runCommand("ls -i '-i'"));
		assertEquals("file -i\n", runCommand("ls 'file -i'"));
		assertEquals("-i\n", runCommand("ls ./-i"));
		assertEquals("-I\n-i\nfile -i\n", runCommand("ls -i"));
	}

	@Test
	void preferLowercaseOnlyInTheAddedSuffix() {
		keys.addAll(Arrays.asList("INTERNET", "interNIC", "international"));
		assertEquals("ls -i intern", tab("ls -i in"));
		assertEquals("lsr -i INtern", tab("lsr -i IN"));
		assertEquals("ls -i INTERN", tab("ls -i INTERN"));
		keys.remove("international");
		assertEquals("ls -i interN", tab("ls -i in"));
		assertEquals("ls interNIC", tab("ls in"));
		keys.remove("interNIC");
		assertEquals("ls -i inTERNET", tab("ls -i in"));
		assertEquals("dl in", tab("dl in"));
	}

	@Test
	void resolveAllCaseVariantsAndPreserveTypedDirectories() {
		keys.addAll(Arrays.asList("Docs/Reports/File.PDF", "docs/reports/file.pdf", "docs/other.txt"));
		assertEquals("/Docs/Reports/\nFile.PDF\n/docs/reports/\nfile.pdf\n",
				runCommand("ls -i /docs/reports/file.pdf"));
		assertEquals("ls -i DOcs/", tab("ls -i DO"));
		assertEquals("ls -i DOcs/rEports/file.pdf", tab("ls -i DOcs/rEports/fi"));
		assertEquals("ls -i \"DOcs/rEports/file.pdf\"", tab("ls -i \"DOcs/rEports/fi"));
		assertEquals("cd DO", tab("cd DO"));
		assertEquals("", runCommand("ls docs/Reports/File.PDF"));
	}

	@Test
	void recursiveWildcardTraversesUnmatchedParentsAndFiltersEveryLevel() {
		keys.addAll(Arrays.asList("A/Sub/Report.PDF", "A/Sub/skip.txt", "B/skip.txt",
				"C.pdf/keep.pdf", "C.pdf/skip.txt", "D.pdf/skip.txt", "root.pdf"));
		assertEquals("C.pdf/\nD.pdf/\nroot.pdf\n", runCommand("ls *.pdf"));
		assertEquals("C.pdf/\n  keep.pdf\nD.pdf/\nroot.pdf\n", runCommand("lsr *.pdf"));
		assertEquals("A/\n  Sub/\n    Report.PDF\nC.pdf/\n  keep.pdf\nD.pdf/\nroot.pdf\n",
				runCommand("lsr -i *.pdf"));
		assertEquals("Sub/\n  Report.PDF\n", runCommand("lsr -i a/*.pdf"));
		assertEquals("C.pdf/\nD.pdf/\n", runCommand("lsr *.pdf/"));
		assertEquals("", runCommand("lsr *.zip"));
	}

	@Test
	void exactDirectoryAndTrailingSlashKeepTheirDistinctBehavior() {
		keys.addAll(Arrays.asList("Dir/a.txt", "Dir/sub/b.txt", "dir/a.txt"));
		assertEquals("Dir/\n  sub/\n  a.txt\n", runCommand("ls Dir"));
		assertEquals("sub/\na.txt\n", runCommand("ls Dir/"));
		assertEquals("Dir/\n  sub/\n  a.txt\ndir/\n  a.txt\n", runCommand("ls -i dir"));
		assertEquals("sub/\n  b.txt\na.txt\n", runCommand("lsr Dir/"));
	}

	@Test
	void helpAliasesAndBareCommands() {
		String help = runCommand("help");
		assertEquals(help, runCommand("?"));
		assertTrue(help.contains("lsr [-i] target-path"));
		assertTrue(help.contains("Must be specified before target-path."));
		assertTrue(requests.isEmpty());
		keys.add("Dir/a.txt");
		assertEquals("Dir/\n", runCommand("ls"));
		assertEquals("Dir/\n  a.txt\n", runCommand("lsr"));
	}

	@Test
	void normalizeRelativePathsAndCompleteQuotedNames() {
		assertEquals("Docs/a", Downloader.resolveTargetPrefix("Docs/sub", "../a"));
		assertEquals("a", Downloader.resolveTargetPrefix("Docs/sub", "/a"));
		assertNull(Downloader.resolveTargetPrefix("Docs", "../../a"));
		keys.add("Docs/My File.PDF");
		assertEquals("My File.PDF\n", runCommand("ls -i 'skip/../docs/my file.pdf'"));
		assertEquals("ls -i \"docs/my File.PDF\"", tab("ls -i \"docs/my"));
		assertFalse(requests.contains("skip/"));
	}
}
