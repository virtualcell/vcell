# Logging into VCell

VCell opens straight to its welcome window. If you signed in before and didn't log out, it signs you
in again; otherwise it connects to the VCell server without signing you in. At the top right of the
welcome window it shows who you are, with the buttons that go with it.

Signing you in again opens your browser. While VCell waits for it, the welcome window says
*Signing in...* and shows **Cancel** where **Sign in** usually is. If your browser asks you to sign in
there and you would rather not, choose **Cancel**: VCell stops waiting for the browser and connects
without signing you in. You stay signed in for the next time VCell starts; log out to stop that.
Choosing **Sign up** or **Work Offline** also stops a sign-in still waiting for the browser.

![](../../images/WelcomeAccount.png)

- **Sign in** (the default button: Enter presses it) opens your default browser to sign in with
  Auth0. At first use you are asked to create a Profile in Auth0 that links to your VCell Username.
  See the [Auth0 Profile Instructions](Auth0ProfilePage.md). Once signed in, you stay signed in, even
  when VCell restarts, until you log out.
- **Sign up** opens your browser on Auth0's sign-up page to make an account, then signs you in with it.
- **Log Out**, once you are signed in, logs you out (in the browser too) and leaves VCell connected
  without signing in.

Without signing in you can browse and open public models and run them on your computer. Sign in to
save models to the VCell database, to run simulations on the VCell servers, and, where the VCell
server requires it, to view simulation results. Signing in doesn't close anything: the models you
have open stay open, and you can then save them. While you are not signed in, the status bar of
every model window shows a **Not signed in — Sign in** button too.

## Working offline

**Work Offline**, at the bottom of the welcome window, stops VCell from connecting to the VCell
server: you can still build models and run them on your computer, but models you create need to be
exported (for example to VCML or SBML) to be kept. VCell remembers the choice, so it starts offline
next time too. Clearing the box connects again, signed in if you were; **Sign in** and **Sign up**
clear it themselves. If the server can't be reached, VCell is offline whether or not the box is
checked, and the model windows show **Offline — Sign in**.
