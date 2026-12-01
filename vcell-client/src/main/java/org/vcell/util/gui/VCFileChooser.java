/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package org.vcell.util.gui;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.FileDialog;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileFilter;

import org.vcell.util.OperatingSystemInfo;
import org.vcell.util.gui.exporter.ExtensionFilter;
/**
 * Insert the type's description here.
 * Creation date: (9/20/2004 4:26:26 PM)
 * @author: Jim Schaff
 */
@SuppressWarnings("serial")
public class VCFileChooser extends javax.swing.JFileChooser implements java.awt.event.ActionListener {
	private String localDialogTitle = null;
	javax.swing.JDialog localDialog = null;
	private int localReturnValue = javax.swing.JFileChooser.ERROR_OPTION;

/**
 * VCFileChooser constructor comment.
 */
public VCFileChooser() {
	super();
	addActionListener(this);
}


/**
 * VCFileChooser constructor comment.
 * @param currentDirectory java.io.File
 */
public VCFileChooser(java.io.File currentDirectory) {
	super(currentDirectory);
	addActionListener(this);
}


/**
 * VCFileChooser constructor comment.
 * @param currentDirectory java.io.File
 * @param fsv javax.swing.filechooser.FileSystemView
 */
public VCFileChooser(java.io.File currentDirectory, javax.swing.filechooser.FileSystemView fsv) {
	super(currentDirectory, fsv);
	addActionListener(this);
}


/**
 * VCFileChooser constructor comment.
 * @param currentDirectoryPath java.lang.String
 */
public VCFileChooser(String currentDirectoryPath) {
	super(currentDirectoryPath);
	addActionListener(this);
}


/**
 * VCFileChooser constructor comment.
 * @param currentDirectoryPath java.lang.String
 * @param fsv javax.swing.filechooser.FileSystemView
 */
public VCFileChooser(String currentDirectoryPath, javax.swing.filechooser.FileSystemView fsv) {
	super(currentDirectoryPath, fsv);
	addActionListener(this);
}


/**
 * VCFileChooser constructor comment.
 * @param fsv javax.swing.filechooser.FileSystemView
 */
public VCFileChooser(javax.swing.filechooser.FileSystemView fsv) {
	super(fsv);
	addActionListener(this);
}


	/**
	 * Invoked when an action occurs.
	 */
public void actionPerformed(java.awt.event.ActionEvent e) {
	if (e.getActionCommand().equals(CANCEL_SELECTION)){
		localReturnValue = CANCEL_OPTION;
		if (localDialog!=null){
			localDialog.dispose();
		}
	}else if (e.getActionCommand().equals(APPROVE_SELECTION)){
		localReturnValue = APPROVE_OPTION;
		if (localDialog!=null){
			localDialog.dispose();
		}
	}
}


	/**
	 * Sets the string that goes in the FileChooser window's title bar.
	 *
	 * @beaninfo
	 *   preferred: true
	 *       bound: true
	 * description: The title of the FileChooser dialog window
	 *
	 * @see #getDialogTitle
	 *
	 */
	public void setDialogTitle(String dialogTitle) {
		super.setDialogTitle(dialogTitle);
		this.localDialogTitle = dialogTitle;
	}

/**
 * Opens the operating system's own file dialog (Finder's on macOS, Explorer's on Windows) where it can do what was asked
 * of this chooser, and the Swing one where it can't: with an accessory, with files and directories both selectable, or
 * for directories anywhere but macOS; and under the debug bridge, which answers only the Swing one. Its filter is the
 * chooser's current one, and the selection, the current directory and the file filter that matches the choice are set as
 * the Swing dialog would set them, so callers read the result the same way.
 */
@Override
public int showOpenDialog(Component parent) {
	if (!this.canUseNativeDialog()) return super.showOpenDialog(parent);
	return this.showNativeOpenDialog(parent);
}

private boolean canUseNativeDialog() {
	if (GraphicsEnvironment.isHeadless()) return false;
	if (org.vcell.client.debug.SwingDebugBridge.isEnabled()) return false; // its choosefile answers the Swing dialog; it can't reach a native one
	if (null != this.getAccessory()) return false;
	if (FILES_ONLY == this.getFileSelectionMode()) return true;
	return DIRECTORIES_ONLY == this.getFileSelectionMode() && OperatingSystemInfo.getInstance().isMac();
}

private int showNativeOpenDialog(Component parent) {
	Window owner = null == parent ? null : parent instanceof Window window ? window : SwingUtilities.getWindowAncestor(parent);
	String title = null != this.localDialogTitle ? this.localDialogTitle : this.getUI().getDialogTitle(this);
	FileDialog fileDialog = owner instanceof Dialog dialog ? new FileDialog(dialog, title, FileDialog.LOAD)
			: new FileDialog(owner instanceof Frame frame ? frame : null, title, FileDialog.LOAD);
	fileDialog.setMultipleMode(this.isMultiSelectionEnabled());
	if (null != this.getCurrentDirectory()) fileDialog.setDirectory(this.getCurrentDirectory().getAbsolutePath());
	boolean directoriesOnly = DIRECTORIES_ONLY == this.getFileSelectionMode();
	if (!directoriesOnly) {
		fileDialog.setFilenameFilter((directory, name) -> this.accept(new File(directory, name)));
		String pattern = VCFileChooser.windowsPattern(this.getFileFilter());
		if (null != pattern && OperatingSystemInfo.getInstance().isWindows()) fileDialog.setFile(pattern); // Windows ignores the FilenameFilter
	}
	String directoriesProperty = "apple.awt.fileDialogForDirectories";
	if (directoriesOnly) System.setProperty(directoriesProperty, "true");
	try {
		fileDialog.setVisible(true); // modal: returns once the user chooses or cancels
	} finally {
		if (directoriesOnly) System.clearProperty(directoriesProperty);
		fileDialog.dispose();
	}
	File[] chosen = fileDialog.getFiles();
	if (null == chosen || 0 == chosen.length) return CANCEL_OPTION;
	if (null != chosen[0].getParentFile()) this.setCurrentDirectory(chosen[0].getParentFile());
	this.setSelectedFile(chosen[0]);
	if (this.isMultiSelectionEnabled()) this.setSelectedFiles(chosen);
	this.selectFilterMatching(chosen[0]);
	return APPROVE_OPTION;
}

// The chosen file came through the current filter, but with "All Files" chosen another of the choosable filters may
// name its type better; callers that read getFileFilter() to learn the type get that one
private void selectFilterMatching(File file) {
	FileFilter current = this.getFileFilter();
	if (null != current && current != this.getAcceptAllFileFilter() && current.accept(file)) return;
	for (FileFilter filter : this.getChoosableFileFilters()) {
		if (filter == this.getAcceptAllFileFilter() || !filter.accept(file)) continue;
		this.setFileFilter(filter);
		return;
	}
}

// "*.xml;*.vcml" for an extension filter, which the Windows dialog takes as its filter; null for any other
private static String windowsPattern(FileFilter filter) {
	if (!(filter instanceof ExtensionFilter extensionFilter)) return null;
	List<String> patterns = new ArrayList<>();
	for (String extension : extensionFilter.getExtensions()) {
		patterns.add("*." + (extension.startsWith(".") ? extension.substring(1) : extension));
	}
	return String.join(";", patterns);
}

/**
 * Pops a custom file chooser dialog with a custom ApproveButton.
 *
 * e.g. filechooser.showDialog(parentWindow, "Run Application");
 * would pop up a filechooser with a "Run Application" button
 * (instead of the normal "Save" or "Open" button).
 *
 * Alternatively, the following code will do the same thing:
 *    JFileChooser chooser = new JFileChooser(null);
 *    chooser.setApproveButtonText("Run Application");
 *    chooser.showDialog(this, null);
 * 
 * PENDING(jeff) - the following method should be added to the api:
 *      showDialog(Component parent);
 *
 * @param   approveButtonText the text of the ApproveButton
 * @return  the return state of the filechooser on popdown:
 *             CANCEL_OPTION, APPROVE_OPTION
 */
public int showDialog(final Component parent, String approveButtonText) {
	if (approveButtonText != null) {
		setApproveButtonText(approveButtonText);
		setDialogType(CUSTOM_DIALOG);
	}

	Frame frame = parent instanceof Frame ? (Frame) parent : (Frame) SwingUtilities.getAncestorOfClass(Frame.class, parent);

	String title = null;

	if (getDialogTitle() != null) {
		title = localDialogTitle; // dialogTitle
	} else {
		title = getUI().getDialogTitle(this);
	}

	localDialog = new javax.swing.JDialog(frame, title, true);
	if(OperatingSystemInfo.getInstance().isMac()) {
		localDialog.setAlwaysOnTop(true);
	}
	java.awt.Container contentPane = localDialog.getContentPane();
	contentPane.setLayout(new java.awt.BorderLayout());
	contentPane.add(this, java.awt.BorderLayout.CENTER);

	localDialog.pack();
	localDialog.setLocationRelativeTo(parent);

	localDialog.setResizable(false);
	try {
		DialogUtils.showModalJDialogOnTop(localDialog, parent);
	} catch (Exception exc) {
		exc.printStackTrace(System.out);
		throw new RuntimeException(exc.getMessage());
	} finally {
		localDialog.dispose();
		localDialog = null;
	}

	return localReturnValue;
}
}
