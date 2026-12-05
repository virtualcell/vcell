#!/usr/bin/perl
# Read-only: lstat (and stat, through a link) each absolute path read from stdin.
# stdout: path, type (F file, D directory, L link, - none), size, mtime, link target. No listing, no writes.
use strict; use warnings; $| = 1;
while (my $p = <STDIN>) {
    chomp $p; next unless length $p;
    my @l = lstat($p);
    if (!@l) { print join("\t", $p, '-', 0, 0, ''), "\n"; next; }
    if (-l _) {
        my $t = readlink($p) // ''; my @s = stat($p);
        print join("\t", $p, 'L', (@s ? $s[7] : -1), (@s ? $s[9] : 0), $t), "\n"; next;
    }
    print join("\t", $p, (-d _ ? 'D' : 'F'), $l[7], $l[9], ''), "\n";
}
