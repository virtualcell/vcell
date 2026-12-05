package cbit.vcell.modeldb;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * {@code delsimsdisk2} deletes live old-style data (docs/ops/result-file-naming-catalog.md §4.1). Its delete path
 * refuses before it reads its arguments, connects to a database, or lists a directory.
 */
@Tag("Fast")
public class DBBackupAndCleanDelsimsdisk2RefusedTest {

	@Test
	public void deletePathRefuses() throws Exception {
		Method m = DBBackupAndClean.class.getDeclaredMethod("deleteSimsFromDiskMethod2", String[].class);
		m.setAccessible(true);
		// arguments that would otherwise name a database and a users directory
		Object args = new String[] {"no-such-host", "vcell", "pw", "ORCL", "/nonexistent/tmp", "/nonexistent/users"};
		InvocationTargetException e = Assertions.assertThrows(InvocationTargetException.class, () -> m.invoke(null, args));
		Assertions.assertInstanceOf(UnsupportedOperationException.class, e.getCause());
		Assertions.assertTrue(e.getCause().getMessage().contains("result-set-reclaim"));
	}
}
