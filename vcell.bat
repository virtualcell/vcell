echo off

set CLASSPATH=.\vcell-client\target\maven-jars\*;.\vcell-client\target\*
set MAIN_CLASS=cbit.vcell.client.VCellClientMain

rem JVM options as the install4j launchers (docker/build/installers/VCell.install4j); --add-opens is Apache Arrow's (FM-16)
set props=--add-exports java.desktop/sun.awt.image=ALL-UNNAMED --add-exports java.desktop/sun.font=ALL-UNNAMED
set props=%props% --add-opens java.base/java.nio=ALL-UNNAMED
set props=%props% -Dvcell.installDir=%~dp0
set props=%props% -Dvcell.softwareVersion=standalone_VCell_7.0
set props=%props% -Dvcell.bioformatsJarFileName=vcell-bioformats-0.0.9-jar-with-dependencies.jar
set props=%props% -Dvcell.bioformatsJarDownloadURL=http://vcell.org/webstart/vcell-bioformats-0.0.9-jar-with-dependencies.jar

echo java %props% -cp %CLASSPATH% %MAIN_CLASS% --api-host=vcellapi.cam.uchc.edu:443

java %props% -cp %CLASSPATH% %MAIN_CLASS% --api-host=vcellapi.cam.uchc.edu:443