@REM Licensed to the Apache Software Foundation (ASF) under one
@REM or more contributor license agreements.  See the NOTICE file
@REM distributed with this work for additional information
@REM regarding copyright ownership.  The ASF licenses this file
@REM to you under the Apache License, Version 2.0 (the
@REM "License"); you may not use this file except in compliance
@REM with the License.  You may obtain a copy of the License at
@REM
@REM    https://www.apache.org/licenses/LICENSE-2.0
@REM
@REM Unless required by applicable law or agreed to in writing,
@REM software distributed under the License is distributed on an
@REM "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
@REM KIND, either express or implied.  See the License for the specific
@REM language governing permissions and limitations under the License.
@echo off
setlocal EnableExtensions EnableDelayedExpansion

if "%MAVEN_USER_HOME%"=="" (
  set "MAVEN_USER_HOME=%USERPROFILE%\.m2"
)

set "MAVEN_PROJECTBASEDIR=%~dp0"
if "%MAVEN_PROJECTBASEDIR:~-1%"=="\" set "MAVEN_PROJECTBASEDIR=%MAVEN_PROJECTBASEDIR:~0,-1%"

set "WRAPPER_PROPS=%MAVEN_PROJECTBASEDIR%\.mvn\wrapper\maven-wrapper.properties"
for /f "usebackq tokens=1,* delims==" %%A in ("%WRAPPER_PROPS%") do (
  if "%%A"=="distributionUrl" set "DISTRIBUTION_URL=%%B"
)

set "DIST_DIR=%MAVEN_USER_HOME%\wrapper\dists\apache-maven-3.9.9"
set "MVN_BIN=%DIST_DIR%\apache-maven-3.9.9\bin\mvn.cmd"

if not exist "%MVN_BIN%" (
  echo Downloading Apache Maven 3.9.9 from %DISTRIBUTION_URL% ...
  if not exist "%DIST_DIR%" mkdir "%DIST_DIR%"
  set "ZIP_FILE=%DIST_DIR%\apache-maven-3.9.9-bin.zip"
  powershell -NoProfile -ExecutionPolicy Bypass -Command "Invoke-WebRequest -Uri '%DISTRIBUTION_URL%' -OutFile '!ZIP_FILE!'; Expand-Archive -Path '!ZIP_FILE!' -DestinationPath '%DIST_DIR%' -Force; Remove-Item '!ZIP_FILE!'"
  if errorlevel 1 (
    echo Failed to download or extract Maven.
    exit /b 1
  )
)

call "%MVN_BIN%" %*
exit /b %ERRORLEVEL%
