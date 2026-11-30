package cbit.vcell.message.server.htc.slurm;

import cbit.vcell.message.server.htc.HtcProxy;
import cbit.vcell.message.server.htc.HtcProxy.HtcJobInfo;
import cbit.vcell.message.server.htc.HtcJobStatus;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.HtcJobID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.util.document.KeyValue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * docs/sched-stop-robustness-proposal.md, change F: dev and prod share the Slurm user and partition, so
 * {@code squeue} lists both sites' jobs. A stop on one site must kill only that site's batch jobs of the simulation,
 * never the other site's job for the same simulation key.
 */
@Tag("Fast")
@ResourceLock("vcellGlobalConfig")
public class SlurmProxyKillJobsTest {

	private String previousServerID;

	@BeforeEach
	public void setSite() {
		previousServerID = System.getProperty(PropertyLoader.vcellServerIDProperty);
		System.setProperty(PropertyLoader.vcellServerIDProperty, "ALPHA");
	}

	@AfterEach
	public void restoreSite() {
		if (previousServerID == null) {
			System.clearProperty(PropertyLoader.vcellServerIDProperty);
		} else {
			System.setProperty(PropertyLoader.vcellServerIDProperty, previousServerID);
		}
	}

	/** squeue's view: both sites' jobs for simulation 123, and another simulation on this site. */
	static class TwoSiteSlurm extends SlurmProxy {
		final List<String> killed = new ArrayList<>();
		final Map<HtcJobInfo, HtcJobStatus> running = new LinkedHashMap<>();

		TwoSiteSlurm(String... jobNames) {
			super(null, "vcell");
			int slurmId = 1000;
			for (String name : jobNames) {
				running.put(new HtcJobInfo(new HtcJobID(Integer.toString(slurmId++), HtcJobID.BatchSystemType.SLURM), name), null);
			}
		}

		@Override
		public Map<HtcJobInfo, HtcJobStatus> getRunningJobs() {
			return running;
		}

		@Override
		public void killJobSafe(HtcJobInfo htcJobInfo) {
			killed.add(htcJobInfo.getJobName());
		}
	}

	@Test
	public void aStopKillsOnlyThisSitesJobsOfTheSimulation() {
		String thisSite = HtcProxy.createHtcSimJobName(new HtcProxy.SimTaskInfo(new KeyValue("123"), 0, 0));
		Assertions.assertEquals("V_ALPHA_123_0_0", thisSite, "job names carry the site");
		TwoSiteSlurm slurm = new TwoSiteSlurm("V_ALPHA_123_0_0", "V_ALPHA_123_1_0", "V_REL_123_0_0", "V_ALPHA_9123_0_0");

		slurm.killJobs("_123_");

		Assertions.assertEquals(List.of("V_ALPHA_123_0_0", "V_ALPHA_123_1_0"), slurm.killed,
				"this site's jobs of simulation 123 only: not prod's V_REL_123_0_0, not simulation 9123");
	}
}
