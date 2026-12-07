@echo off
rem Builds CodeVision into codevision.jar (needs a JDK 17+).
if exist out rmdir /s /q out
mkdir out
dir /s /b src\*.java > sources.txt
javac -d out @sources.txt || exit /b 1
echo Main-Class: codevision.Main> out\manifest.txt
jar cfm codevision.jar out\manifest.txt -C out codevision
del sources.txt
echo Built codevision.jar. Run:  java -jar codevision.jar
