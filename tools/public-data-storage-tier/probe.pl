#!/usr/bin/perl
# Read-only probe of a batch of simulation datasets on primary and secondary storage.
# usage: perl probe.pl [primary_root=/simdata] [secondary_root=/simdata_secondary] < datasets
# stdin: lines "<user> <simKey> <jobIndex>".
# stdout: F lines (one per file found):  F user key job name  P_type P_size P_mtime P_link  S_type S_size S_mtime S_link
#         DS lines (one per dataset):    DS user key job files_found primary_userdir_type secondary_userdir_type
# type: F file, D directory, L symlink (size -1 if the target does not resolve in this pod), - none, ? not checked.
#
# Only lstat/stat/readlink of names built from the dataset's own key and job (as SimulationData names them), and a
# read of the dataset's .log (its first bytes say non-spatial or not; PDE logs name their unzipped data files).
# No directory listing, no writes. The log decides the location, as SimulationData.SimDataFileLocator does: the
# new-style then old-style log on primary, then on secondary. A dataset with no log is not probed further.
use strict; use warnings;
my ($P, $S) = ($ARGV[0] // '/simdata', $ARGV[1] // '/simdata_secondary');
my @common  = ('.functions', '.ida', '.ode', '.nc', '.stochbi', '.species', '.gdat');
my @spatial = ('.mesh', '.mesh.hdf5', '.meshmetrics', '.subdomains', '.h5', '.comsoldat', '.vcg', '.fvinput',
               '.movingboundaryindex', '.dataProcOutput', '.hdf5', '.zip', '.hdf5.zip', '.hrvs');
sub entry {
    my ($path) = @_;
    my @l = lstat($path);
    return ('-', 0, 0, '') unless @l;
    if (-l _) { my $t = readlink($path) // ''; my @s = stat($path); return ('L', (@s ? $s[7] : -1), (@s ? $s[9] : 0), $t); }
    return ((-d _ ? 'D' : 'F'), $l[7], $l[9], '');
}
my %dirtype;
sub dtype { my ($root, $u) = @_; my $k = "$root/$u"; $dirtype{$k} //= (entry($k))[0]; return $dirtype{$k}; }
$| = 1;
while (my $line = <STDIN>) {
    chomp $line; next unless $line =~ /^(\S+)\s+(\d+)\s+(\d+)$/;
    my ($u, $k, $j) = ($1, $2, $3);
    my @logs = ("SimID_${k}_${j}_");
    push @logs, "SimID_${k}_" if $j == 0;   # old style, job 0 only
    my ($pre, @lp, @ls);
    # SimDataFileLocator's order: new then old style on primary, then new then old style on secondary
    for my $root ($P, $S) {
        for my $cand (@logs) {
            my @e = entry("$root/$u/$cand.log");
            next if $e[0] eq '-';
            $pre = $cand; last;
        }
        last if $pre;
    }
    if (!$pre) { print join("\t", 'DS', $u, $k, $j, 0, dtype($P, $u), dtype($S, $u)), "\n"; next; }
    my %seen; my $found = 0;
    my $probe = sub {   # primary always; secondary only when primary has no real file there
        my ($name, $both) = @_;
        return 0 if $seen{$name}++;
        my @p = entry("$P/$u/$name");
        my @s = ($both || $p[0] ne 'F') ? entry("$S/$u/$name") : ('?', 0, 0, '');
        return 0 if $p[0] eq '-' && $s[0] eq '-';
        $found++;
        print join("\t", 'F', $u, $k, $j, $name, @p, @s), "\n";
        return 1;
    };
    $probe->("$pre.log", 1);
    my ($logpath) = grep { -r $_ } ("$P/$u/$pre.log", "$S/$u/$pre.log");
    my $head = '';
    if ($logpath && open(my $fh, '<', $logpath)) { read($fh, $head, 3); close $fh; }
    my $nonSpatial = $head =~ /^(IDA|ODE|NFS)/;
    $probe->($pre . $_) for @common;
    $probe->($pre . "_$j.simtask.xml");
    next_ds: {
        last next_ds if $nonSpatial;
        $probe->($pre . $_) for @spatial;
        (my $id = $pre) =~ s/_$//; $probe->($id . '.hdf5');
        for my $ext ('.zip', '.hdf5.zip') {
            for (my $i = 0; $i < 10000; $i++) { last unless $probe->($pre . sprintf('%02d', $i) . $ext); }
        }
        for (my $i = 1; $i < 100000; $i++) { last unless $probe->($pre . sprintf('_%03d', $i) . '.smoldynOutput'); }
        # unzipped data files the log names (old runs)
        my $zipped = grep { /\.zip$/ } keys %seen;
        if (!$zipped && $logpath && open(my $fh, '<', $logpath)) {
            my $n = 0;
            while (my $l = <$fh>) {
                last if ++$n > 200000;
                while ($l =~ /(SimID_\d+_[^\s]*?\.(sim|particle))/g) { $probe->($1); }
            }
            close $fh;
        }
    }
    print join("\t", 'DS', $u, $k, $j, $found, dtype($P, $u), dtype($S, $u)), "\n";
}
