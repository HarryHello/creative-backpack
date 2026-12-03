package io.github.harryhello.creativebackpack;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.SQLException;
import java.util.Properties;
import java.nio.file.Path;

/** Keep the bundled JDBC driver and its natives isolated from drivers supplied by other mods. */
final class BackpackSqliteDriver {
    private static final String RESOURCE = "/creative_backpack_lib/sqlite-jdbc.jar";
    private static Driver driver;

    private BackpackSqliteDriver() {}

    static Connection connect(Path path) throws SQLException {
        var connection = driver().connect("jdbc:sqlite:" + path.toAbsolutePath(), new Properties());
        if (connection == null) throw new SQLException("SQLite did not recognize its connection URL");
        return connection;
    }

    private static synchronized Driver driver() throws SQLException {
        if (driver != null) return driver;
        Path jar = null;
        try (var input = BackpackSqliteDriver.class.getResourceAsStream(RESOURCE)) {
            if (input == null) throw new IOException("Missing bundled SQLite JDBC");
            jar = Files.createTempFile("creative-backpack-jdbc-", ".jar");
            jar.toFile().deleteOnExit();
            Files.copy(input, jar, StandardCopyOption.REPLACE_EXISTING);
            var loader = new PrivateDriverLoader(jar.toUri().toURL());
            try {
                driver = (Driver) Class.forName("org.sqlite.JDBC", true, loader).getConstructor().newInstance();
            } catch (ReflectiveOperationException | LinkageError ex) {
                loader.close();
                throw ex;
            }
            return driver;
        } catch (IOException | ReflectiveOperationException | LinkageError ex) {
            throw new SQLException("Could not load Creative Backpack's bundled SQLite driver", ex);
        }
    }

    private static final class PrivateDriverLoader extends URLClassLoader {
        PrivateDriverLoader(URL url) {
            super(new URL[] {url}, BackpackSqliteDriver.class.getClassLoader());
        }
        @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (!name.startsWith("org.sqlite.")) return super.loadClass(name, resolve);
            synchronized (getClassLoadingLock(name)) {
                var type = findLoadedClass(name);
                if (type == null) type = findClass(name);
                if (resolve) resolveClass(type);
                return type;
            }
        }
        @Override public URL getResource(String name) {
            if (name.startsWith("org/sqlite/")) return findResource(name);
            return super.getResource(name);
        }
    }
}
