package core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PackageIdTest {

    @Test
    void getFullName_formatsEcosystemNameAndVersion() {
        PackageId npmPkg = new PackageId("npm", "cross-spawn", "7.0.3");
        PackageId scopedNpmPkg = new PackageId("npm", "@babel/core", "7.24.0");
        PackageId mavenPkg = new PackageId("maven", "org.apache.logging.log4j:log4j-core", "2.14.1");

        assertEquals("npm:cross-spawn@7.0.3", npmPkg.getFullName());
        assertEquals("npm:@babel/core@7.24.0", scopedNpmPkg.getFullName());
        assertEquals("maven:org.apache.logging.log4j:log4j-core@2.14.1", mavenPkg.getFullName());
    }

    @Test
    void recordAccessors_returnExpectedFields() {
        PackageId pkg = new PackageId("pypi", "requests", "2.31.0");

        assertEquals("pypi", pkg.ecosystem());
        assertEquals("requests", pkg.name());
        assertEquals("2.31.0", pkg.version());
    }

    @Test
    void equalsAndHashCode_followValueEquality() {
        PackageId first = new PackageId("npm", "lodash", "4.17.21");
        PackageId identical = new PackageId("npm", "lodash", "4.17.21");
        PackageId differentVersion = new PackageId("npm", "lodash", "4.17.20");

        assertEquals(first, identical);
        assertEquals(first.hashCode(), identical.hashCode());
        assertNotEquals(first, differentVersion);
    }
}