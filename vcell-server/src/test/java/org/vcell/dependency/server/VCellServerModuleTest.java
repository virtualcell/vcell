package org.vcell.dependency.server;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.lang.reflect.Field;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.google.inject.AbstractModule;
import com.google.inject.Guice;

import cbit.vcell.field.db.LocalExternalDataIdentifierServiceImpl;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.ExternalDataIdentifierService;

/**
 * The server processes' module must fill DataSetControllerImpl's static field data lookup, or every function using
 * vcField(...) fails in the RPC data service (docs/api-v2-field-values-mesh-design.md §9 row 7, "Found on the way" (a)).
 */
@Tag("Fast")
public class VCellServerModuleTest {

    private Object saved;

    @BeforeEach
    void clear() throws Exception {
        saved = lookup().get(null);
        lookup().set(null, null);
    }

    @AfterEach
    void restore() throws Exception {
        lookup().set(null, saved);
    }

    @Test
    void theServerModuleInstallsTheFieldDataLookup() throws Exception {
        Guice.createInjector(new VCellServerModule());
        assertNotNull(lookup().get(null), "DataSetControllerImpl.extDataIDService not injected");
    }

    /** Negative control: binding the service alone, as the module did before, leaves the static field unset. */
    @Test
    void bindingTheServiceWithoutRequestingStaticInjectionLeavesItUnset() throws Exception {
        Guice.createInjector(new AbstractModule() {
            @Override
            protected void configure() {
                bind(ExternalDataIdentifierService.class).toInstance(new LocalExternalDataIdentifierServiceImpl());
            }
        });
        assertNull(lookup().get(null));
    }

    private static Field lookup() throws NoSuchFieldException {
        Field f = DataSetControllerImpl.class.getDeclaredField("extDataIDService");
        f.setAccessible(true);
        return f;
    }
}
