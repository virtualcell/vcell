# Logging into VCell

When VCell starts and you are not signed in, the welcome window offers two choices.

![](../../images/VCellLoginPopup.png)

- **Sign in / Sign up** (the default button: Enter presses it) opens your default browser to sign in
  with Auth0, or to create an account. At first use you are asked to create a Profile in Auth0 that
  links to your VCell Username. See the [Auth0 Profile Instructions](Auth0ProfilePage.md). Once
  signed in, you stay signed in, even when VCell restarts, until you log out.
- **Continue without signing in** lets you browse and open public models and run them on your
  computer. Sign in to save models to the VCell database, to run simulations on the VCell servers,
  and, where the VCell server requires it, to view simulation results. If the VCell server cannot be
  reached, VCell works offline: models you create need to be exported (for example to VCML or SBML)
  to be kept.

Not signing in is not remembered: the welcome window asks again each time VCell starts, until you
sign in. While you are not signed in, the status bar of every VCell window shows a **Not signed in —
Sign in** button (**Offline — Sign in** when the server cannot be reached). It signs you in without
closing anything: the models you have open stay open, and you can then save them.
