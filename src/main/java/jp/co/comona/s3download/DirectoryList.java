package jp.co.comona.s3download;

import java.util.ArrayList;
import java.util.List;

import software.amazon.awssdk.services.s3.model.S3Object;

/** Holds one level of a listing and prints its ancestors on demand. */
final class DirectoryList {
	private static final int LEAST_FILE_WIDTH = 12;
	private static final int LEAST_SIZE_WIDTH = 2;
	private static final String LEAD_CHARS = "  ";

	private final DirectoryList parent;
	private final String heading;
	private final String indent;
	private final List<ListItem> files = new ArrayList<>();
	private boolean printed;

	DirectoryList(DirectoryList parent, String heading) {
		this.parent = parent;
		this.heading = heading;
		indent = parent == null ? "" : parent.indent + LEAD_CHARS;
	}

	/** Delay unmatched directories until a descendant matches, then print each only once. */
	void show() {
		if (printed) {
			return;
		}
		if (parent != null) {
			parent.show();
			System.out.println(parent.indent + heading);
		} else if (!heading.isEmpty()) {
			System.out.println(heading);
		}
		printed = true;
	}

	void addFile(String name, S3Object object) {
		files.add(new ListItem(name, object.size(), object.lastModified()));
	}

	/** Keep the original directory-first ordering and per-directory column widths. */
	void printFiles() {
		if (files.isEmpty()) {
			return;
		}
		show();
		int nameWidth = LEAST_FILE_WIDTH;
		int sizeWidth = LEAST_SIZE_WIDTH;
		for (ListItem item : files) {
			nameWidth = Math.max(nameWidth, item.getNameWidth());
			sizeWidth = Math.max(sizeWidth, item.getSizeWidth());
		}
		for (ListItem item : files) {
			System.out.println(indent + item.getPrintLine(nameWidth, sizeWidth));
		}
	}
}
