package cbit.vcell.client;

import org.vcell.documentation.HelpButton;
import org.vcell.documentation.HelpContext;
import cbit.vcell.client.laf.NestedMenuBar;
import cbit.vcell.client.laf.VCellFonts;
import java.awt.BorderLayout;
import java.awt.RenderingHints;
import java.awt.Graphics2D;
import java.awt.Graphics;
import java.awt.Color;
import java.awt.ComponentOrientation;
import java.awt.BasicStroke;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog.ModalityType;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.HeadlessException;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.event.WindowListener;
import java.util.ArrayList;
import java.util.Objects;

import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JMenuBar;
import javax.swing.Icon;
import javax.swing.JMenuItem;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.client.logicalwindow.LWChildDialog;
import org.vcell.client.logicalwindow.LWChildFrame;
import org.vcell.client.logicalwindow.LWSize;
import org.vcell.client.logicalwindow.LWContainerHandle;
import org.vcell.client.logicalwindow.LWFrameOrDialog;
import org.vcell.client.logicalwindow.LWHandle;
import org.vcell.client.logicalwindow.LWHandle.LWModality;
import org.vcell.client.logicalwindow.LWNamespace;
import org.vcell.client.logicalwindow.LWTitledDialog;
import org.vcell.client.logicalwindow.LWTraits;
import org.vcell.client.logicalwindow.LWTraits.InitialPosition;
import org.vcell.util.gui.ShortcutsWizard;
import org.vcell.util.ProgrammingException;
import org.vcell.util.gui.GuiUtils;

import cbit.vcell.client.desktop.TopLevelWindow;
import cbit.vcell.client.desktop.simulation.SimulationWindow;
import cbit.vcell.client.title.TitleChanger;
import cbit.vcell.solver.TempSimulation;
//import cbit.vcell.client.desktop.biomodel.ChildWindowListener;
import edu.uchc.connjur.wb.ExecutionTrace;



public class ChildWindowManager {
	/** component name of the detach/reattach control; selected by name in debug-bridge scenarios */
	public static final String ATTACHMENT_TOGGLE_NAME = "DetachWindowToggle";

	private final ArrayList<ChildWindow> childWindows = new ArrayList<ChildWindow>();
	
	private JFrame parent = null;
	private LWContainerHandle owner = null; 
	private static final Logger LG = LogManager.getLogger(ChildWindowManager.class);
	private interface ManagedChild {
		ChildWindowManager getChildWindowManager(); 
	}
	
	/**
	 * issue: window z-order. Modeless child windows are now OWNED windows ({@link LWChildDialog},
	 * an owned modeless JDialog) rather than un-owned {@link LWChildFrame}s. An un-owned JFrame could
	 * only be kept above its parent by a best-effort {@code Window.toFront()}, which modern macOS
	 * (13.3+/Sonoma cooperative activation) and Windows (foreground lock) refuse for a non-foreground
	 * app — the "child window hides behind the document window" bug. A natively-owned window is kept
	 * above its owner by the OS itself. Trade-off (accepted): no independent taskbar button; the child
	 * travels with its owner. Mirrors the already-owned {@link ParentModalChild} (modal) sibling.
	 * See {@code docs/windowing-design-patterns.md} §7.
	 */
	@SuppressWarnings("serial")
	private static class ModelessChild extends LWChildDialog implements ManagedChild {
		private final ChildWindowManager childWindowManager;
		private ModelessChild(ChildWindowManager cwm,LWContainerHandle parent, String title, LWTraits tr) throws HeadlessException {
			super(parent, title);
			Objects.requireNonNull(cwm);
			childWindowManager = cwm;
			traits = tr;
		}

		@Override
		public String menuDescription() {
			return getTitle( );
		}
		
		public ChildWindowManager getChildWindowManager() {
			return childWindowManager; 
		}
	}
	/**
	 * The DETACHED counterpart of {@link ModelessChild}: an un-owned {@link LWChildFrame}.
	 *
	 * Owning a child window buys OS-guaranteed z-order (see ModelessChild), but the price is
	 * paid by the user: a Dialog has no taskbar/dock button and, not being a Frame, has no
	 * iconified state at all, so it cannot be minimised; and because the OS keeps it above its
	 * owner, on a small screen it can cover the document window with no way to raise that
	 * window above it. Detaching trades the z-order guarantee back for an ordinary top-level
	 * window the user can minimise, stack and arrange freely.
	 *
	 * Still a logical-window child, so it keeps its place in the Window menu and in
	 * {@link ChildWindowManager#findChildWindowManager(Component)} - only the NATIVE ownership
	 * is given up, not the logical parentage.
	 */
	@SuppressWarnings("serial")
	private static class DetachedModelessChild extends LWChildFrame implements ManagedChild {
		private final ChildWindowManager childWindowManager;
		private DetachedModelessChild(ChildWindowManager cwm, LWContainerHandle parent, String title, LWTraits tr) throws HeadlessException {
			super(parent, title);
			Objects.requireNonNull(cwm);
			childWindowManager = cwm;
			traits = tr;
		}

		@Override
		public String menuDescription() {
			return getTitle();
		}

		@Override
		public ChildWindowManager getChildWindowManager() {
			return childWindowManager;
		}
	}

	@SuppressWarnings("serial")
	private static class ParentModalChild extends LWTitledDialog implements ManagedChild {
		private final ChildWindowManager childWindowManager;

		public ParentModalChild(ChildWindowManager cwm, LWContainerHandle parent, String title, LWTraits tr) {
			super(parent, title);
			Objects.requireNonNull(cwm);
			childWindowManager = cwm;
			traits = tr; 
		}

		@Override
		public ChildWindowManager getChildWindowManager() {
			return childWindowManager; 
		}
		
	}
	
	/**
	 * The detach/reattach affordance, drawn rather than shipped as a bitmap so it follows the
	 * look and feel's foreground colour and stays crisp on a HiDPI display.
	 *
	 * A window outline with an arrow leaving it (detach available) or returning to it
	 * (reattach available). Direction is the whole message, so the two states read
	 * differently at a glance instead of relying on the tooltip alone.
	 */
	@SuppressWarnings("serial")
	private static class AttachmentIcon implements Icon {
		private static final int SIZE = 16;
		private final boolean bOut;      // true = arrow leaving the window, i.e. "detach"

		private AttachmentIcon(boolean bOut) {
			this.bOut = bOut;
		}

		@Override
		public int getIconWidth() {
			return SIZE;
		}

		@Override
		public int getIconHeight() {
			return SIZE;
		}

		@Override
		public void paintIcon(Component c, Graphics g, int x, int y) {
			Graphics2D g2 = (Graphics2D) g.create();
			try {
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
				g2.translate(x, y);
				Color fg = (c == null || c.getForeground() == null) ? Color.DARK_GRAY : c.getForeground();
				g2.setColor(c != null && !c.isEnabled() ? Color.GRAY : fg);
				g2.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

				// A window outline left open at the top-right, where the arrow passes. This is
				// the familiar "open in new window" mark, so detaching reads without a legend.
				// No title bar: at 16px the extra line only muddies it.
				g2.drawLine(1, 6, 6, 6);
				g2.drawLine(1, 6, 1, 14);
				g2.drawLine(1, 14, 10, 14);
				g2.drawLine(10, 14, 10, 9);

				if (bOut) {
					// leaving: tip at the far corner, head legs folding back down the shaft
					g2.drawLine(7, 8, 14, 1);
					g2.drawLine(14, 1, 9, 1);
					g2.drawLine(14, 1, 14, 6);
				} else {
					// returning: the mirror, with the tip placed IN the opening rather than
					// inside the outline - overlapping the edge turns it to mush at this size
					g2.drawLine(15, 1, 9, 7);
					g2.drawLine(9, 7, 14, 7);
					g2.drawLine(9, 7, 9, 2);
				}
			} finally {
				g2.dispose();
			}
		}
	}

	/**
	 * @param title not null
	 * @param modality not null
	 * @return implementing class
	 */
	private LWFrameOrDialog createContainerImplementation(String title,LWModality modality, boolean parentCentered,
			boolean detached, boolean keepPosition) {
		// LWManager positions a window in componentShown, i.e. AFTER setBounds and after the
		// caller has had its say. That is right for a window opening for the first time and
		// wrong when we are rebuilding one the user has already placed: it would drag the
		// window back onto its parent. NOT_LW_MANAGED opts out of that.
		LWTraits traits = keepPosition ? new LWTraits(InitialPosition.NOT_LW_MANAGED)
				: parentCentered ? new LWTraits(InitialPosition.CENTERED_ON_PARENT)
						: new LWTraits(InitialPosition.STAGGERED_ON_PARENT);
		if (owner == null) {
			// every ChildWindowManager host is an LWTopFrame, so findLWOwner(parent) always resolves an
			// owner. A null owner would mean a non-LW host was introduced — fail loudly rather than fall
			// back to an un-owned dialog (the retired JDiagAdapter transition path).
			throw new IllegalStateException("ChildWindowManager has no logical-window owner for parent " + parent
					+ "; the host frame must extend LWTopFrame");
		}
		switch (modality) {
		case MODELESS:
			// detach is only meaningful for modeless windows; a parent-modal window that the
			// user could send behind its parent would be a trap (unreachable modal blocker).
			return detached ? new DetachedModelessChild(this,owner, title,traits)
							: new ModelessChild(this,owner, title,traits);
		case PARENT_ONLY:
			return new ParentModalChild(this,owner, title,traits);
		}
		throw new UnsupportedOperationException("Modality " + modality + " not supported");
	}

	public class ChildWindow {
		
		private WindowListener windowListener = new WindowAdapter(){
//			public void windowActivated(WindowEvent e) {}
//			public void windowClosed(WindowEvent e) { }
			public void windowClosing(WindowEvent e) {
				for (ChildWindowListener listener : listeners){
					listener.closing(ChildWindow.this);
				}
				if (ChildWindow.this != null) {
					closeChildWindow(ChildWindow.this);
				}
			}
//			public void windowDeactivated(WindowEvent e) {}
//			public void windowDeiconified(WindowEvent e) {}
//			public void windowIconified(WindowEvent e) {}
//			public void windowOpened(WindowEvent e) {}
		};

		
		private Container contentPane;
		private Object contextObject;
		private LWFrameOrDialog impl;
		
		private String title = null;
		private Dimension preferredSize = null;
		private Boolean resizable = null;
		private Boolean pack = null;
		private Dimension size = null;
		private LWSize lwSize = null;
		private Boolean isCenteredOnParent = true;
		private boolean detached = false;
		/** bounds carried across a detach/reattach, which must rebuild the window */
		private Rectangle rememberedBounds = null;
		private java.awt.Dimension rememberedDesignSize = null; // the remembered window's size before text-size scaling
		private LWModality shownModality = null;
		
		
		private ArrayList<ChildWindowListener> listeners = new ArrayList<ChildWindowListener>();
	
		private ChildWindow(Container contentPane, Object aContextObject, String title) {
			this.contentPane = contentPane;
			this.contextObject = aContextObject;
			this.title = title;
		}
		
		public void setIsCenteredOnParent(){
			if (impl==null){
				isCenteredOnParent = true;
				return;
			}
			throw new IllegalStateException("must be called before show( )");
		}
		
		public void addChildWindowListener(ChildWindowListener childWindowListener) {
			listeners.add(childWindowListener);
		}
		
		public void close(){
			closeChildWindow(this);
		}
		
		private void dispose(){			
			if (impl != null){
				impl.setVisible(false);
				if (LG.isDebugEnabled()) {
					LG.debug(impl.getTitle() + " sizes\n" + GuiUtils.getPreferredSizes(impl.self()));
				}
				impl.dispose();
				impl = null;
			} else {
				//DebugUtils.stop("ChildWindowManager.ChildWindow.dispose(): I was just asked to displose of a null JDialog ");
			}
		}
		
		private Container getContentPane() {
			return this.contentPane;
		}
		
		private Object getContextObject() {
			return contextObject;
		}
				
		public JFrame getParent() {
			return parent;
		}
		
		boolean isShowing() {
			if (impl!=null){
				return impl.isShowing();
			}else{
				return false;
			}
		}
		
		/**
		 * @deprecated a window's preferred size isn't scaled with the text; use {@link #setSize(LWSize)}
		 */
		@Deprecated
		public void setPreferredSize(Dimension preferredSize){
			this.preferredSize = preferredSize;
			if (impl!=null){
				impl.setPreferredSize(preferredSize);
			}
		}
		
		void setResizable(boolean resizable){
			this.resizable = resizable;
			if (impl!=null){
				impl.setResizable(resizable);
			}
		}

		public void pack(){
			this.pack = true;
			if (impl!=null){
				impl.pack();
			}
		}
		
	
		/**
		 * Sizes the window in ems, so it grows and shrinks with the text (see {@link LWSize}). Overrides
		 * {@link #pack()}: use {@link LWSize#fit()} for that.
		 */
		public void setSize(LWSize lwSize){
			this.lwSize = lwSize;
			if (impl!=null){
				lwSize.applyTo(impl.self());
			}
		}

		/**
		 * @deprecated a size in pixels; use {@link #setSize(LWSize)}
		 * @param i
		 * @param j
		 */
		@Deprecated
		public void setSize(int i, int j) {
			this.size = new Dimension(i,j);
			if (impl!=null){
				impl.setSize(i,j);
			}
		}
		
		/**
		 * @deprecated a size in pixels; use {@link #setSize(LWSize)}
		 * @param dim
		 */
		@Deprecated
		public void setSize(Dimension dim){
			this.size = dim;
			if (impl!=null){
				impl.setSize(dim);
			}
		}
		public void setTitle(String title) {
			this.title = title;
			if (impl!=null){
				impl.setTitle(title);
			}
		}
		public String getTitle(){
			return this.title;
		}
		/**
		 * show with specified modality 
		 * @throws ProgrammingException if previously shown with different modality 
		 */
		public void show(LWModality modality) {
			if (impl != null)  {
				if (impl.getLWModality() != modality) {
					throw new ProgrammingException("Requested modality " + modality + " is different from previous " + impl.getLWModality());
				}
				impl.setVisible(true);
				return;
			}
			if (LG.isDebugEnabled()) {
				LG.debug(ExecutionTrace.justClassName(ChildWindowManager.this) + " making a child window.  My parent is a "+ this.getParent().getName());
			}	
			shownModality = modality;
			impl = createContainerImplementation(title,modality,isCenteredOnParent,detached,rememberedBounds != null);
			impl.addWindowListener(windowListener);
			{ //assemble pieces
				Container cp = impl.getContentPane();
				cp.setLayout(new BorderLayout());
				// The window-list control earns its place only once this window is detached.
				// While it is attached it is pinned above its owner, so jumping to another
				// window from here does not actually reveal that window - it stays underneath.
				// Detached, the window is independent and can be minimized, and the list is
				// then the way back to it.
				JMenuBar mb = (detached || modality != LWModality.MODELESS)
						? LWNamespace.createRightSideIconMenuBar()
						: new NestedMenuBar();
				mb.setComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT);
				// a "?" at the far right, when a help page explains what the window shows
				HelpButton help = HelpContext.windowHelpButton(this.contentPane);
				if (help != null) mb.add(help, 0);
				if (modality == LWModality.MODELESS) {
					mb.add(createAttachmentMenuItem());
				}
				cp.add(mb,BorderLayout.NORTH);
				cp.add(contentPane, BorderLayout.CENTER);
			}

			impl.setAlwaysOnTop(false);
			if (preferredSize != null){
				impl.setPreferredSize(preferredSize);
			}
			if (pack!=null && pack){
				impl.pack();
				if (LG.isDebugEnabled()) {
					
				}
			}

			if (resizable != null){
				impl.setResizable(resizable);
			}
			if (size != null){
				impl.setSize(size);
			}
			if (lwSize != null){
				lwSize.applyTo(impl.self());
			}

			if (rememberedBounds != null) {
				// coming back from a detach/reattach: keep the window exactly where the user
				// had it rather than re-centring it on the parent.
				impl.self().setBounds(rememberedBounds);
				VCellFonts.carryDesignSize(rememberedDesignSize, impl.self()); // its size is already scaled
				rememberedBounds = null;
				rememberedDesignSize = null;
			} else if (isCenteredOnParent != null) {
				impl.setLocationRelativeTo(impl.getParent());
			}
			impl.toFront();
			impl.setVisible(true);
			
			return;
		}

		/**
		 * show as {@link LWHandle.LWModality#MODELESS}
		 * @throws ProgrammingException if {@link #showModal()} previously called
		 */
		public void show(){
			show(LWModality.MODELESS);
		}
		public void hide(){
			impl.setVisible(false);
		}
		/**
		 * show as {@link LWHandle.LWModality#PARENT_ONLY}
		 * @throws ProgrammingException if {@link #show()} previously called
		 */
		public void showModal() {
			show(LWModality.PARENT_ONLY);
		}

		public boolean isDetached() {
			return detached;
		}

		/**
		 * Detach this window from its document window, or re-attach it.
		 *
		 * A window's native owner is fixed when it is created, so this cannot be flipped in
		 * place - the window is rebuilt. That is cheap here only because ChildWindow already
		 * keeps the caller's contentPane separate from the window it is currently sitting in,
		 * and rebuilds that window on every show(). The content pane, and therefore all viewer
		 * state, is carried across untouched; the user sees the window's frame change, not its
		 * contents reload.
		 *
		 * Position and size are carried across too, so a detach does not move the window out
		 * from under the mouse.
		 */
		public void setDetached(boolean bDetached) {
			if (detached == bDetached) {
				return;
			}
			if (shownModality != null && shownModality != LWModality.MODELESS) {
				throw new IllegalStateException("only a MODELESS child window can be detached");
			}
			detached = bDetached;
			if (impl == null) {
				return;         // not realized yet; the flag alone is enough
			}
			boolean wasVisible = impl.isVisible();
			rememberedBounds = impl.self().getBounds();
			rememberedDesignSize = VCellFonts.designSize(impl.self()); // so the new window isn't scaled to the text size again
			// take the content pane back BEFORE disposing, so it is never disposed with the window
			impl.getContentPane().remove(contentPane);
			dispose();
			if (wasVisible) {
				show(shownModality == null ? LWModality.MODELESS : shownModality);
			}
		}

		private JMenuItem createAttachmentMenuItem() {
			final JMenuItem item = new JMenuItem(new AttachmentIcon(!detached));
			// icon only, matching the window-list control alongside it. The name is the handle
			// the debug-bridge scenario selects it by, now that there is no text to match on.
			item.setName(ATTACHMENT_TOGGLE_NAME);
			item.setToolTipText(detached
					? "Reattach: keep in front of the document window"
					: "Detach: allow minimizing, but no longer kept in front");
			// A JMenuItem in a JMenuBar is stretched to fill the bar by the bar's BoxLayout,
			// which would turn every bit of empty menu-bar space into a detach button. Clamp
			// the WIDTH only: clamping the height too squashed the item to 9px - under the
			// icon's 16 - and clipped the glyph, but only once this was the sole control in
			// the bar, with nothing else to hold the row open.
			Dimension pref = item.getPreferredSize();
			item.setMaximumSize(new Dimension(pref.width, Integer.MAX_VALUE));
			item.addActionListener(e -> setDetached(!detached));
			return item;
		}

		public void toFront() {
			if(impl != null){
				if (LG.isDebugEnabled()) {
					LG.debug(impl.getTitle() + " toFront( )");
				}
				impl.toFront();
			}
			else { 
				LG.debug(" toFront( ) called on unrealized window");
			}
		}
		
		public void logFocusLoss( ) {
			if(impl != null){
					
				
			}
			
		}
	};   
	
	/**
	 * @param component not null 
	 * @return ChildWindowManager
	 * @throws ProgrammingException if unable to find ChildWindowManager
	 */
	public static ChildWindowManager findChildWindowManager(Component component){
		ManagedChild mc = LWNamespace.findOwnerOfType(ManagedChild.class, component);
		if (mc != null) {
			return mc.getChildWindowManager( );
		}
		if (LG.isDebugEnabled()) {
			LG.debug(ExecutionTrace.justClassName(component) + " does not have ManagedChild parent");
		}
		
		TopLevelWindow dw = LWNamespace.findOwnerOfType(TopLevelWindow.class, component);
		if (dw != null) {
			return dw.getChildWindowManager();
		}
		
		throw new ProgrammingException("ChildWindowManager.findChildWindowManager(Component) could not find a ChildWindowManager for component: "+component.getName()+" which is a "+component.getClass().getCanonicalName());
	}
	
	public ChildWindowManager(JFrame parent){
		this.parent = parent;
		owner = LWNamespace.findLWOwner(parent);
		ShortcutsWizard.addCloseWindowShortcut(this.parent.getRootPane());
	}
	
	public ChildWindow addChildWindow(Container contentPane, Object contextObject, String title){
		if (getChildWindowFromContentPane(contentPane)!=null){
			throw new IllegalArgumentException("child window with content pane already exists");
		}
		if (getChildWindowFromContext(contextObject)!=null){
			throw new IllegalArgumentException("child window with contextobject "+contextObject+" already exists, title='"+title+"'");
		}
		
		ChildWindow childWindow = new ChildWindow(contentPane, contextObject, title);
		childWindows.add(childWindow);
		// a child window has no menu bar: give its content the document window's Undo/Redo shortcuts
		if (this.parent instanceof cbit.vcell.client.desktop.DocumentWindow documentWindow && contentPane instanceof javax.swing.JComponent jComponent) {
			documentWindow.addUndoRedoShortcuts(jComponent);
		}
		return childWindow;
	}
	
	public ChildWindow addChildWindow(Container contentPane, TitleChanger titleChanger){
		ChildWindow cw = addChildWindow(contentPane, titleChanger, titleChanger.getTitle( ));
		titleChanger.addTitleListener( titleEvent -> cw.setTitle( titleEvent.getTitle() ) );
		return cw;
	}
	
	
	public ChildWindow addChildWindow(Container contentPane, Object contextObject, String title, boolean resizable){
		ChildWindow childWindow = addChildWindow(contentPane, contextObject, title);
		childWindow.setResizable(resizable);
		return childWindow;
	}
	
	public void closeAllChildWindows(){
		for (ChildWindow c : childWindows) {
			c.dispose();
		}
		childWindows.clear( );
	}
	
	/**
	 * Closes every child window except those whose context object <code>keep</code> accepts.
	 * @param keep true for a context object whose window should stay open
	 */
	public void closeChildWindowsExcept(java.util.function.Predicate<Object> keep){
		for (ChildWindow childWindow : this.getAllChildWindows()) {
			if (keep.test(childWindow.getContextObject())) continue;
			this.closeChildWindow(childWindow);
		}
	}

	public void closeChildWindow(ChildWindow childWindow){
		if(childWindow != null) {
			childWindow.dispose();
			childWindows.remove(childWindow);
		}
	}

	
	public ChildWindow[] getAllChildWindows(){
		return childWindows.toArray(new ChildWindow[childWindows.size()]);
	}

	public ChildWindow getChildWindowFromContentPane(Container contentPane){
		for (ChildWindow child : childWindows){
			if (child.getContentPane()==contentPane){
				return child;
			}
		}
		return null;
	}

	public ChildWindow getChildWindowFromContext(Object contextObject){
		for (ChildWindow child : childWindows){
			if (child.getContextObject().equals(contextObject)){
				return child;
			}
		}
		return null;
	}

	public SimulationWindow getTempSimWindow(String simID) {
		for (ChildWindow child : childWindows){
			if (child.getContextObject() instanceof SimulationWindow &&
				((SimulationWindow)child.getContextObject()).getSimulation() instanceof TempSimulation &&
				((SimulationWindow)child.getContextObject()).getSimulation().getKey().toString().equals(simID)){
				return (SimulationWindow)child.getContextObject();
			}
		}
		return null;
		
	}
}
	
	