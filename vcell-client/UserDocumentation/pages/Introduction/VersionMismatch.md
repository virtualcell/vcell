# Version Mismatch

> **AI-drafted page.** An AI assistant wrote this page from VCell's source code. The VCell
> development team has not yet reviewed it, so it may be incomplete or wrong.
> ([Tracking issue](https://github.com/virtualcell/vcell/issues/2226))

Each time VCell connects to the VCell servers, it asks which version is current. What it does depends on
how old your copy is:

- **A newer version is available.** The window's footer shows a quiet **Newer version available**
  notification. You can keep working, and update when it suits you.
- **An update is recommended.** VCell offers to install the latest version when it starts, and the
  footer shows an **Update recommended** warning. You can decline, and still log in and work.
- **An update is required.** Your copy is too old to work with the servers. VCell offers the update when
  it starts, and does not connect until you update. You can still work without connecting.

Click the **?** beside the notice to open this page. The notice names both versions, for example
"VCell 9.0.1 (build 02) is available; this is 9.0.0 (build 01)."

For the quiet notification, versions are compared by their first three numbers (major, minor and patch,
as in 9.0.0), so a different build alone does not show it.

If the servers are updated while VCell is running and an update is then recommended, VCell also shows a
message. **Save your work** first, then exit and restart VCell.

## How to update

1. Click the notice in the window's footer, then **Update Now...**.
2. VCell asks you to save any changes, then closes. If you cancel, VCell stays open and nothing is updated.
3. The installer opens. Follow it to download and install the latest version, then start VCell.

If there is no **Update Now...** button, or the installer does not open, download the current version from
https://vcell.org.

Once your copy is up to date, the notice no longer appears.
