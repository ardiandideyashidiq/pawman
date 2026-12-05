package com.rdndds.pawman.core.root;

interface IRootFsService {
    String readFile(String path);
    String[] readBatch(in String[] paths);
    boolean writeSysfs(String path, String value, boolean lockReadOnly);
    String[] readThermalZones();
}
