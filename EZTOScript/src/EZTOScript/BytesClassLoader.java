package EZTOScript;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.net.URL;
import java.net.MalformedURLException;
import java.util.Collections;
import java.util.Enumeration;


public class BytesClassLoader extends ClassLoader {
    final HashMap<String,File> indexedClasses = new HashMap();
    final ArrayList<File> notindexedJars = new ArrayList<>();

    final HashMap<String, ArrayList<File>> indexedResources = new HashMap<>();
    BytesClassLoader(File dir, ClassLoader parent) throws IllegalArgumentException {
        super(parent);
        if (!dir.exists())
            throw new IllegalArgumentException(dir.getAbsolutePath());
        if (dir.isDirectory()) {
            var fs = dir.listFiles((f)->f.getName().endsWith(".class")||f.getName().endsWith(".jar"));
            if (fs == null)
                throw new IllegalArgumentException(dir.getAbsolutePath());
            for (var file: fs) {
                indexFile(file);
            }
        } else {
            var dirName = dir.getName();
            if (!dirName.endsWith(".jar")&&!dirName.endsWith(".class"))
                throw new IllegalArgumentException(dir.getAbsolutePath());
            indexFile(dir);
        }
    }


    private void indexFile(File file) {
        if (file.getName().endsWith(".jar")) {
            try (JarFile jar = new JarFile(file)) {
                var entries = jar.entries();
                while (entries.hasMoreElements()) {
                    JarEntry entry = entries.nextElement();
                    if (!entry.isDirectory()) {
                        if (entry.getName().endsWith(".class")) {
                            indexedClasses.put("jar:" + "\\" + entry.getName(), file);
                        }
                        indexedResources
                                .computeIfAbsent(entry.getName(), k -> new ArrayList<>())
                                .add(file);
                    }
                }
            } catch (IOException ignored) {
                notindexedJars.add(file);
            }
        }
        else {
            indexedClasses.put(file.getName(),file);
        }
    }

    @Override
    protected Class<?> findClass(final String name) throws ClassNotFoundException {
        for (var entry : indexedClasses.entrySet()) {
            String i = entry.getKey();
            File j = entry.getValue();
            if (i.startsWith("jar:")) {
                var classFile = i.substring(5);
                var className = classFile.replace('/', '.').substring(0,classFile.length()-".class".length());
                if (className.equals(name)) {
                    try (var jar = new JarFile(j);
                         InputStream is = jar.getInputStream(jar.getEntry(classFile))) {
                        var byts = is.readAllBytes();
                        return defineClass(name, byts, 0, byts.length);
                    } catch (IOException e) {
                        throw new ClassNotFoundException(name,e);
                    }
                }
            } else {
                if (i.substring(0,i.length()-".class".length()).equals(name)) {
                    try {
                        var bytes = Files.readAllBytes(j.toPath());
                        return defineClass(name,bytes,0,bytes.length);
                    } catch (IOException e) {
                        throw new ClassNotFoundException(name,e);
                    }
                }
            }
        }
        for(var file: notindexedJars) {
            var c = loadClassFromJar(file,name);
            if (c!=null)
                return c;
        }
        throw new ClassNotFoundException(name);
    }

    private Class<?> loadClassFromJar(File file, String name) {
        try (JarFile jar = new JarFile(file)) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (!entry.isDirectory()) {
                    var entryName = entry.getName();
                    if (entryName.endsWith(".class")&&
                        entryName.replace("/",".")
                            .replace(".class","")
                            .equals(name)) {
                        try (var is = jar.getInputStream(entry)) {
                            var byts = is.readAllBytes();
                            return defineClass(name, byts, 0, byts.length);
                        }
                    }
                }
            }
        } catch (IOException e) {
            return null;
        }
        return null;
    }

    @Override
    protected URL findResource(String name) {
        var files = indexedResources.get(name);
        if (files == null || files.isEmpty()) return null;
        return toJarURL(files.get(0), name);
    }

    @Override
    protected Enumeration<URL> findResources(String name) {
        var files = indexedResources.getOrDefault(name, new ArrayList<>());
        var urls = new ArrayList<URL>();
        for (var f : files) {
            var url = toJarURL(f, name);
            if (url != null) urls.add(url);
        }
        return Collections.enumeration(urls);
    }

    private URL toJarURL(File jarFile, String entryName) {
        try {
            String fileUrl = jarFile.toURI().toURL().toString();
            return new URL("jar:" + fileUrl + "!/" + entryName);
        } catch (MalformedURLException e) {
            return null;
        }
    }
}