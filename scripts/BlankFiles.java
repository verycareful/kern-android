// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright (c) 2026 Sricharan Suresh (github.com/verycareful)

import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.file.Path;
import java.util.Optional;

import org.apache.poi.ooxml.POIXMLDocument;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFStyle;
import org.apache.poi.xwpf.usermodel.XWPFStyles;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageMar;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageSz;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTStyle;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STStyleType;

/**
 * Writes blank.docx and blank.xlsx, the files Create copies for a new Word or Excel file, into
 * the folder given as the first argument. Run it through make-blank-files.sh.
 */
public final class BlankFiles {

    /** A4 in twips (twentieths of a point), with margins of one inch. */
    private static final int PAGE_WIDTH = 11906;
    private static final int PAGE_HEIGHT = 16838;
    private static final int MARGIN = 1440;

    /** Font sizes are given in half points. */
    private static final int BODY_SIZE = 22;
    private static final int TITLE_SIZE = 56;
    private static final int HEADING1_SIZE = 32;
    private static final int HEADING2_SIZE = 26;

    public static void main(String[] args) throws IOException {
        Path folder = Path.of(args[0]);
        try (XWPFDocument document = new XWPFDocument()) {
            addStyles(document);
            setPage(document);
            document.createParagraph();
            anonymise(document);
            try (OutputStream out = new FileOutputStream(folder.resolve("blank.docx").toFile())) {
                document.write(out);
            }
        }
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            workbook.createSheet("Sheet1");
            anonymise(workbook);
            try (OutputStream out = new FileOutputStream(folder.resolve("blank.xlsx").toFile())) {
                workbook.write(out);
            }
        }
    }

    /** The styles the Word editor gives a paragraph. */
    private static void addStyles(XWPFDocument document) {
        XWPFStyles styles = document.createStyles();
        addStyle(styles, "Normal", "Normal", BODY_SIZE, false, -1);
        addStyle(styles, "Title", "Title", TITLE_SIZE, false, -1);
        addStyle(styles, "Heading1", "heading 1", HEADING1_SIZE, true, 0);
        addStyle(styles, "Heading2", "heading 2", HEADING2_SIZE, true, 1);
    }

    private static void addStyle(XWPFStyles styles, String id, String name, int halfPoints, boolean bold, int outlineLevel) {
        CTStyle style = CTStyle.Factory.newInstance();
        style.setStyleId(id);
        style.addNewName().setVal(name);
        style.setType(STStyleType.PARAGRAPH);
        if (id.equals("Normal")) {
            style.setDefault(true);
        } else {
            style.addNewBasedOn().setVal("Normal");
            style.addNewNext().setVal("Normal");
        }
        style.addNewQFormat();
        if (outlineLevel >= 0) {
            style.addNewPPr().addNewOutlineLvl().setVal(BigInteger.valueOf(outlineLevel));
        }
        var run = style.addNewRPr();
        run.addNewSz().setVal(BigInteger.valueOf(halfPoints));
        run.addNewSzCs().setVal(BigInteger.valueOf(halfPoints));
        if (bold) {
            run.addNewB();
        }
        styles.addStyle(new XWPFStyle(style));
    }

    private static void setPage(XWPFDocument document) {
        CTSectPr section = document.getDocument().getBody().addNewSectPr();
        CTPageSz size = section.addNewPgSz();
        size.setW(BigInteger.valueOf(PAGE_WIDTH));
        size.setH(BigInteger.valueOf(PAGE_HEIGHT));
        CTPageMar margins = section.addNewPgMar();
        BigInteger margin = BigInteger.valueOf(MARGIN);
        margins.setTop(margin);
        margins.setBottom(margin);
        margins.setLeft(margin);
        margins.setRight(margin);
    }

    /** No author, date or library name: a new file says nothing of where it was made. */
    private static void anonymise(POIXMLDocument document) {
        var core = document.getProperties().getCoreProperties();
        core.setCreator("");
        core.setCreated(Optional.empty());
        document.getProperties().getExtendedProperties().getUnderlyingProperties().setApplication("Kern");
    }
}
